# Cinema Booking — AWS Infrastructure (Terraform)

Provisions a production-shaped AWS environment for Cinema Booking:

- **VPC** (`terraform-aws-modules/vpc/aws`): 3 AZs with public, private (EKS), and database subnets plus NAT Gateway.
- **EKS** (`terraform-aws-modules/eks/aws`): Kubernetes 1.31 cluster with IRSA, managed node group, and core add-ons (`coredns`, `kube-proxy`, `vpc-cni`, `aws-ebs-csi-driver`).
- **ECR**: Private container repositories for all 6 microservices + frontend with immutable tags, push scanning, and retention lifecycle policy.
- **RDS PostgreSQL 16**: Encrypted instance in isolated database subnets, reachable only from the EKS node security group. After provisioning, run `infra/postgres/init.sql` to create the per-service databases and roles (`movie_db`, `cinema_db`, `booking_db`, `payment_db`, `keycloak_db`).
- **ElastiCache Redis 7.1**: Encrypted replication group for atomic Lua seat holds, rate limiting, and WebSocket pub/sub.
- **MSK (optional)**: Toggle `enable_msk = true` to provision a 2-broker `kafka.t3.small` cluster instead of running KRaft Kafka inside EKS.

## Usage

```bash
cd infra/terraform/aws
cp terraform.tfvars.example terraform.tfvars
# Edit terraform.tfvars and (optionally) uncomment backend.tf for S3 + DynamoDB state

terraform init
terraform fmt -check -recursive
terraform validate
terraform plan -out tfplan
terraform apply tfplan
```

Connect `kubectl` to the new cluster:

```bash
$(terraform output -raw configure_kubectl)
```

## Teardown

```bash
terraform destroy
```

> **Note**: EKS control plane, NAT Gateway, RDS, ElastiCache, and MSK incur hourly AWS charges. Always run `terraform destroy` when finished testing.
