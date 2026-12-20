output "vpc_id" {
  description = "VPC ID"
  value       = module.vpc.vpc_id
}

output "eks_cluster_name" {
  description = "EKS cluster name"
  value       = module.eks.cluster_name
}

output "eks_cluster_endpoint" {
  description = "EKS API server endpoint"
  value       = module.eks.cluster_endpoint
}

output "configure_kubectl" {
  description = "Command to update local kubeconfig for EKS"
  value       = "aws eks update-kubeconfig --region ${var.aws_region} --name ${module.eks.cluster_name}"
}

output "ecr_repository_urls" {
  description = "Map of service name to ECR repository URL"
  value       = { for k, repo in aws_ecr_repository.services : k => repo.repository_url }
}

output "rds_endpoint" {
  description = "RDS PostgreSQL hostname:port"
  value       = aws_db_instance.postgres.endpoint
}

output "rds_master_username" {
  description = "RDS master username"
  value       = aws_db_instance.postgres.username
}

output "rds_master_password" {
  description = "Generated RDS master password (store in Secrets Manager / External Secrets)"
  value       = random_password.rds_master.result
  sensitive   = true
}

output "redis_primary_endpoint" {
  description = "ElastiCache Redis primary endpoint"
  value       = aws_elasticache_replication_group.redis.primary_endpoint_address
}

output "msk_bootstrap_brokers" {
  description = "MSK bootstrap brokers (null when enable_msk=false)"
  value       = var.enable_msk ? aws_msk_cluster.kafka[0].bootstrap_brokers : null
}

output "msk_bootstrap_brokers_tls" {
  description = "MSK TLS bootstrap brokers (null when enable_msk=false)"
  value       = var.enable_msk ? aws_msk_cluster.kafka[0].bootstrap_brokers_tls : null
}
