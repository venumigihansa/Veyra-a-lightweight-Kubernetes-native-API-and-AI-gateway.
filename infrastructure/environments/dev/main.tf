locals {
  name = "gihansa-gateway-${var.environment}"
  tags = { Project = "gihansa-gateway", Environment = var.environment, ManagedBy = "terraform" }
}

module "vpc" {
  source  = "terraform-aws-modules/vpc/aws"
  version = "6.5.1"
  name = local.name
  cidr = "10.40.0.0/16"
  azs             = ["${var.aws_region}a", "${var.aws_region}b", "${var.aws_region}c"]
  private_subnets = ["10.40.0.0/20", "10.40.16.0/20", "10.40.32.0/20"]
  public_subnets  = ["10.40.128.0/24", "10.40.129.0/24", "10.40.130.0/24"]
  enable_nat_gateway = true
  single_nat_gateway = var.environment == "dev"
  enable_dns_hostnames = true
  public_subnet_tags = { "kubernetes.io/role/elb" = "1" }
  private_subnet_tags = { "kubernetes.io/role/internal-elb" = "1" }
  tags = local.tags
}

module "eks" {
  source = "../../modules/eks"
  name = local.name
  kubernetes_version = var.kubernetes_version
  vpc_id = module.vpc.vpc_id
  private_subnet_ids = module.vpc.private_subnets
  node_instance_types = ["m7g.large"]
  tags = local.tags
}

resource "aws_s3_bucket" "backups" {
  bucket_prefix = "${local.name}-backups-"
  force_destroy = false
}
resource "aws_s3_bucket_versioning" "backups" {
  bucket = aws_s3_bucket.backups.id
  versioning_configuration { status = "Enabled" }
}
resource "aws_s3_bucket_server_side_encryption_configuration" "backups" {
  bucket = aws_s3_bucket.backups.id
  rule { apply_server_side_encryption_by_default { sse_algorithm = "AES256" } }
}
resource "aws_s3_bucket_public_access_block" "backups" {
  bucket = aws_s3_bucket.backups.id
  block_public_acls       = true
  block_public_policy     = true
  ignore_public_acls      = true
  restrict_public_buckets = true
}

resource "aws_acm_certificate" "gateway" {
  domain_name = var.domain_name
  validation_method = "DNS"
  lifecycle { create_before_destroy = true }
}
resource "aws_route53_record" "certificate" {
  for_each = { for option in aws_acm_certificate.gateway.domain_validation_options : option.domain_name => option }
  zone_id = var.route53_zone_id
  name = each.value.resource_record_name
  type = each.value.resource_record_type
  records = [each.value.resource_record_value]
  ttl = 60
}
resource "aws_acm_certificate_validation" "gateway" {
  certificate_arn = aws_acm_certificate.gateway.arn
  validation_record_fqdns = [for record in aws_route53_record.certificate : record.fqdn]
}

resource "aws_secretsmanager_secret" "runtime" {
  name = "${local.name}/runtime"
  recovery_window_in_days = 30
}
