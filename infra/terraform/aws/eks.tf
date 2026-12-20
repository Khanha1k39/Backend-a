module "eks" {
  source  = "terraform-aws-modules/eks/aws"
  version = "~> 21.30"

  cluster_name    = "${local.name_prefix}-eks"
  cluster_version = var.eks_cluster_version

  vpc_id     = module.vpc.vpc_id
  subnet_ids = module.vpc.private_subnets

  cluster_endpoint_public_access           = true
  enable_cluster_creator_admin_permissions = true
  enable_irsa                              = true

  cluster_addons = {
    coredns = {
      most_recent = true
    }
    kube-proxy = {
      most_recent = true
    }
    vpc-cni = {
      most_recent = true
    }
    aws-ebs-csi-driver = {
      most_recent = true
    }
  }

  eks_managed_node_groups = {
    general = {
      name           = "general"
      instance_types = var.eks_node_instance_types
      capacity_type  = "ON_DEMAND"
      min_size       = var.eks_node_min_size
      desired_size   = var.eks_node_desired_size
      max_size       = var.eks_node_max_size
      disk_size      = 30

      labels = {
        workload = "general"
      }
    }
  }
}
