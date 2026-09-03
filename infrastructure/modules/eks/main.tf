module "eks" {
  source  = "terraform-aws-modules/eks/aws"
  version = "21.25.0"

  name               = var.name
  kubernetes_version = var.kubernetes_version
  endpoint_public_access = true
  enable_irsa            = true
  vpc_id                   = var.vpc_id
  subnet_ids               = var.private_subnet_ids
  control_plane_subnet_ids = var.private_subnet_ids

  addons = {
    coredns                = {}
    kube-proxy             = {}
    vpc-cni                = { before_compute = true }
    aws-ebs-csi-driver     = {}
  }

  eks_managed_node_groups = {
    platform = {
      instance_types = var.node_instance_types
      min_size = 2
      desired_size = 3
      max_size = 6
      capacity_type = "ON_DEMAND"
    }
  }
  enable_cluster_creator_admin_permissions = true
  tags = var.tags
}
