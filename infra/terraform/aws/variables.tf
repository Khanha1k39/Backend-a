variable "aws_region" {
  description = "AWS region to deploy infrastructure into"
  type        = string
  default     = "ap-southeast-1"
}

variable "project_name" {
  description = "Project prefix for all AWS resources"
  type        = string
  default     = "cinema-booking"
}

variable "environment" {
  description = "Deployment environment (dev, staging, prod)"
  type        = string
  default     = "staging"
}

variable "vpc_cidr" {
  description = "CIDR block for the VPC"
  type        = string
  default     = "10.20.0.0/16"
}

variable "availability_zones" {
  description = "List of AZs (at least 2 required for EKS/RDS/MSK)"
  type        = list(string)
  default     = ["ap-southeast-1a", "ap-southeast-1b", "ap-southeast-1c"]
}

variable "single_nat_gateway" {
  description = "Use a single NAT Gateway to reduce dev/staging cost (set false for HA prod)"
  type        = bool
  default     = true
}

variable "eks_cluster_version" {
  description = "Kubernetes version for EKS"
  type        = string
  default     = "1.31"
}

variable "eks_node_instance_types" {
  description = "EC2 instance types for EKS managed node group"
  type        = list(string)
  default     = ["t3.large"]
}

variable "eks_node_min_size" {
  type    = number
  default = 2
}

variable "eks_node_desired_size" {
  type    = number
  default = 2
}

variable "eks_node_max_size" {
  type    = number
  default = 5
}

variable "services" {
  description = "Microservices and frontend requiring ECR repositories"
  type        = set(string)
  default = [
    "api-gateway",
    "movie-service",
    "cinema-service",
    "booking-service",
    "payment-service",
    "notification-service",
    "frontend",
  ]
}

variable "rds_instance_class" {
  description = "RDS PostgreSQL instance class"
  type        = string
  default     = "db.t4g.micro"
}

variable "rds_allocated_storage" {
  description = "Initial RDS storage in GiB"
  type        = number
  default     = 20
}

variable "rds_multi_az" {
  description = "Enable Multi-AZ for RDS (recommended for production)"
  type        = bool
  default     = false
}

variable "redis_node_type" {
  description = "ElastiCache Redis node type"
  type        = string
  default     = "cache.t4g.micro"
}

variable "redis_num_cache_clusters" {
  description = "Number of Redis nodes in the replication group"
  type        = number
  default     = 1
}

variable "enable_msk" {
  description = "Provision an AWS Managed Streaming for Apache Kafka (MSK) cluster"
  type        = bool
  default     = false
}

variable "msk_instance_type" {
  description = "MSK broker instance type (smallest supported is kafka.t3.small)"
  type        = string
  default     = "kafka.t3.small"
}

variable "msk_kafka_version" {
  description = "Apache Kafka version on MSK"
  type        = string
  default     = "3.7.x"
}

variable "extra_tags" {
  description = "Additional tags applied to all resources"
  type        = map(string)
  default     = {}
}
