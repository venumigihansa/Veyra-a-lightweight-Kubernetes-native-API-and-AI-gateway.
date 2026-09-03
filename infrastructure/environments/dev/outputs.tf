output "cluster_name" { value = module.eks.cluster_name }
output "backup_bucket" { value = aws_s3_bucket.backups.id }
output "certificate_arn" { value = aws_acm_certificate.gateway.arn }
output "runtime_secret_arn" { value = aws_secretsmanager_secret.runtime.arn }
