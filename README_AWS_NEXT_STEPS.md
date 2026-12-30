# TicketDesk: Current Status and AWS Next Steps

This file is the current Java-project status and the practical AWS deployment
checklist. The existing `README.md` was left unchanged as requested; it still
contains Python/FastAPI instructions that do not match the current Java API.

## What is working now

- The API is a Java 21 / Spring Boot 3.5 application. The frontend is vanilla
  JavaScript, the S3 thumbnail Lambda is Python, and AWS infrastructure is
  defined in Terraform.
- The previous AWS SSM paginator compilation error is fixed.
- `mvn -B -f app/pom.xml verify` passes: 4 Java tests, no failures. This
  includes the no-database contract: `/` and `/health` respond, while `/api/*`
  returns 503 when no database is configured.
- `python -m pytest lambda/tests -q` passes: 15 Lambda tests. `boto3` had to be
  installed in this development environment for local test collection.
- The API image and full Compose stack built and became healthy before the
  latest API changes. The Docker daemon did not respond during the latest
  verification attempt, so the latest source has **not** been rebuilt or
  rechecked in Compose yet.

## What is not verified or deployed

- Nothing has been provisioned in AWS. There is no AWS CLI or Terraform
  executable available here, and AWS identity/access has not been verified.
- This folder is not currently a Git repository and has no commit. Terraform's
  image-tag lookup requires a Git `HEAD`; GitHub Actions also requires a GitHub
  remote.
- No AWS `terraform.tfvars`/remote backend configuration has been created.
- The live S3 upload + Lambda thumbnail flow, CloudFront/ALB behavior,
  dashboards/alarms, CI/CD deployment, and k6 load test have not been verified.
- The stack is a cost-bearing POC, not production-ready HA: the defaults use
  one ECS task and a single-AZ `db.t4g.micro`. RDS, ALB, Fargate, and interface
  VPC endpoints can continue to incur charges while left running.

## Next steps, in order

### 1. Prepare the workstation and repository

Use Git Bash or WSL on Windows; the Terraform image-tag helper is a Bash script.
Install/verify Git, Docker Desktop, Java 21, Maven 3.9+, AWS CLI v2, Terraform
1.6+, Python 3.12, `jq`, `make`, and `k6` (k6 is needed for the load test).
Ensure Docker Desktop is running:

```bash
git --version
docker info
java -version
mvn -version
aws --version
terraform version
python --version
bash --version
```

Create or clone the intended GitHub repository. If initializing this folder,
review the staged files before committing; never stage `.env`, real credentials,
`*.tfvars`, Terraform state, or `backend.hcl`.

```bash
git init -b main
git add -A
git status --short
# Run a secret scan before committing.
git commit -m "Prepare TicketDesk AWS POC"
git remote add origin https://github.com/<OWNER>/<REPO>.git
git push -u origin main
```

The GitHub repository must be the same `owner/name` configured for the
bootstrap OIDC role. Do not paste AWS keys, passwords, or tokens into this file
or chat.

### 2. Configure AWS access and approve the spend

Use AWS IAM Identity Center/SSO or an approved local AWS profile. Do not use
long-lived keys in the application or GitHub. Verify that the selected identity
and account are the intended ones before creating resources:

```bash
aws configure sso --profile ticketdesk
aws sso login --profile ticketdesk
export AWS_PROFILE=ticketdesk
export AWS_REGION=ap-south-1
aws sts get-caller-identity
```

Before `terraform apply`, set an AWS Budget/alert and agree on a spend ceiling.
The infrastructure includes RDS, ALB, ECS/Fargate, CloudFront, S3, Lambda, and
multiple VPC endpoints. Do not apply until the account, region, resource prefix,
alarm email, and cost approval are confirmed.

### 3. Run local validation before AWS

From the repository root:

```bash
mvn -B -f app/pom.xml verify
python -m pip install -r lambda/requirements.txt boto3 pytest
python -m pytest lambda/tests -q
docker compose config
docker compose up --build -d
docker compose ps
curl http://localhost:8000/health
```

Exercise the browser at `http://localhost:8000`: create a ticket, filter it,
add a comment, move it through valid statuses, and check dashboard counts.
Uploads need an S3 bucket, local AWS permissions, and a bucket CORS rule that
allows `http://localhost:8000`. Stop the local stack with
`docker compose down` when finished.

### 4. Bootstrap Terraform state and GitHub OIDC

Copy and edit the example values; use a unique lowercase prefix and the exact
GitHub `owner/name`:

```bash
cp bootstrap/terraform.tfvars.example bootstrap/terraform.tfvars
```

Set the bootstrap variables in `bootstrap/terraform.tfvars`, then run:

```bash
terraform -chdir=bootstrap init
terraform -chdir=bootstrap plan
terraform -chdir=bootstrap apply
terraform -chdir=bootstrap output
```

The bootstrap creates remote-state resources and the GitHub OIDC deploy role.
Keep its local state safe and do not destroy the bootstrap while the application
stack still uses its remote state.

### 5. Plan and deploy the application stack

Copy and edit the application variables:

```bash
cp infra/terraform.tfvars.example infra/terraform.tfvars
```

Set `prefix`, `owner`, `cost_center`, `environment`, `aws_region`, and
`alarm_email`. Then initialize the S3 backend using the bootstrap outputs:

```bash
STATE_BUCKET=$(terraform -chdir=bootstrap output -raw state_bucket_name)
LOCK_TABLE=$(terraform -chdir=bootstrap output -raw lock_table_name)
terraform -chdir=infra init \
  -backend-config="bucket=$STATE_BUCKET" \
  -backend-config="key=infra/terraform.tfstate" \
  -backend-config="region=$AWS_REGION" \
  -backend-config="encrypt=true" \
  -backend-config="dynamodb_table=$LOCK_TABLE"
terraform -chdir=infra validate
terraform -chdir=infra plan
```

Review the plan, resource count, region, tags, and estimated costs. Only after
approval, apply interactively:

```bash
terraform -chdir=infra apply
terraform -chdir=infra output
```

Terraform builds and pushes API/Lambda images, creates the AWS stack, and may
take several minutes while RDS and ECS become ready. Confirm the SNS email
subscription from the message AWS sends.

### 6. Verify AWS behavior end to end

Run the deployed smoke test:

```bash
APP_URL=$(terraform -chdir=infra output -raw cloudfront_url)
ALB_URL=$(terraform -chdir=infra output -raw alb_url)
curl "$ALB_URL/"
curl "$ALB_URL/health"
curl "$APP_URL/health"
python scripts/smoke_test.py "$APP_URL"
```

The smoke test checks ticket creation, filtering, status progression, comments,
dashboard counts, direct presigned S3 upload/download, and the image thumbnail
generated by Lambda. Then verify in AWS that:

- ECS tasks are healthy in private subnets; the ALB target is healthy.
- RDS is private, encrypted, backed up, and its password is managed in Secrets
  Manager.
- Frontend and attachment buckets are private; CloudFront uses OAC.
- The uploaded original is under `attachments/`, and an image thumbnail is
  under `thumbnails/`. PDFs intentionally have no thumbnail.
- API/Lambda logs have finite retention, the dashboard has data, and all three
  alarms send to the confirmed SNS subscription.
- Required tags and least-privilege IAM policies are present.

### 7. Configure CI/CD and prove performance

Set the GitHub Actions secret and repository variables from Terraform outputs:

```bash
gh secret set AWS_ROLE_ARN --body "$(terraform -chdir=bootstrap output -raw github_deploy_role_arn)"
gh variable set AWS_REGION --body "$AWS_REGION"
gh variable set ECR_REPOSITORY --body "$(terraform -chdir=infra output -raw ecr_repository_name)"
gh variable set ECS_CLUSTER --body "$(terraform -chdir=infra output -raw ecs_cluster_name)"
gh variable set ECS_SERVICE --body "$(terraform -chdir=infra output -raw ecs_service_name)"
gh variable set TASK_DEFINITION_FAMILY --body "$(terraform -chdir=infra output -raw ecs_task_definition_family)"
gh variable set CONTAINER_NAME --body "api"
gh variable set APP_URL --body "$APP_URL"
```

Confirm the workflow succeeds from `main`, deploys the commit-SHA image, and
passes its post-deploy smoke test. Separately prove that a failing test or
secret scan blocks deployment, using a safe temporary test branch and no real
secrets.

Run the prescribed load sanity test only after the healthy deployment:

```bash
BASE_URL="$APP_URL" k6 run scripts/load_test.js
```

It uses 20 virtual users for about six minutes and requires the HTTP failure
rate to stay below 1% (the target is zero errors). Record request count, error
rate, p95 latency, ECS CPU/memory, RDS CPU/connections, and any alarms. This is
a POC sanity check, not a production capacity certification; increase task/DB
capacity only after reviewing measured results and cost.

### 8. Finish sign-off and avoid unwanted AWS charges

Complete the 34-item checklist and five pass/fail gates in
[`AFTER_DEVELOPMENT_STEPS.md`](./AFTER_DEVELOPMENT_STEPS.md), including a
destroy-and-rebuild test, README fresh-clone walkthrough, and one-page cost
report. After the demo, destroy the application stack first:

```bash
terraform -chdir=infra destroy
```

Destroy bootstrap resources only after the application stack is gone and the
remote state is no longer needed. Verify no tagged application resources remain
and check Cost Explorer afterward.

## Repository cleanup note

No existing documentation or project files were deleted. `BUILD_PROMPT.md` and
`AFTER_DEVELOPMENT_STEPS.md` are the specification and acceptance runbook, not
duplicate README files. This new file is separate so the existing `README.md`
remains untouched as requested.
