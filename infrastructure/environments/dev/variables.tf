variable "aws_region" { type = string; default = "ap-south-1" }
variable "environment" { type = string; default = "dev" }
variable "kubernetes_version" { type = string; default = "1.35" }
variable "domain_name" { type = string }
variable "route53_zone_id" { type = string }
