# Remote Terraform state with S3 encryption + DynamoDB state locking.
# Uncomment after creating the bootstrap S3 bucket and DynamoDB lock table:
#
#   aws s3api create-bucket --bucket cinema-booking-tfstate --region ap-southeast-1 \
#     --create-bucket-configuration LocationConstraint=ap-southeast-1
#   aws s3api put-bucket-versioning --bucket cinema-booking-tfstate \
#     --versioning-configuration Status=Enabled
#   aws dynamodb create-table --table-name cinema-booking-tflock \
#     --attribute-definitions AttributeName=LockID,AttributeType=S \
#     --key-schema AttributeName=LockID,KeyType=HASH \
#     --billing-mode PAY_PER_REQUEST --region ap-southeast-1
#
# terraform {
#   backend "s3" {
#     bucket         = "cinema-booking-tfstate"
#     key            = "aws/prod/terraform.tfstate"
#     region         = "ap-southeast-1"
#     dynamodb_table = "cinema-booking-tflock"
#     encrypt        = true
#   }
# }
