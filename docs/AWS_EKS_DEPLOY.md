# AWS EKS 最低成本部署與清理手冊

本文件說明如何以**最低雲端成本**將 `spin-the-wheel` 部署至 **AWS EKS (`us-east-1`)**，提供可從外部公開存取的 AWS Application Load Balancer (ALB) 端點，並附上完整拆除步驟確保展示後零殘留費用。

---

## 1. 最低成本架構與費用估算

- **區域與版本**：`us-east-1`，EKS Kubernetes `1.37`
- **運算節點**：`1 × t3.medium` **Spot Instance**（2 vCPU / 4 GiB RAM，上限 17 Pods）
- **網路優化**：Public Subnet + **停用 NAT Gateway**（省約 \$33/月）；PostgreSQL 與 Redis 嚴格限定 `ClusterIP` 僅供叢集內部 Pod 通訊
- **權限最小化**：啟用 OIDC + **IRSA** 綁定 `aws-load-balancer-controller`，Pod 內絕不放置任何 AWS Access Key
- **預估費用**：約 **\$0.14 / 小時**（EKS Control Plane \$0.10 + `t3.medium` Spot ~\$0.013 + ALB ~\$0.025 + EBS/ECR ~\$0.002），**展示 5 小時後拆除總費用 < \$0.75 USD**

> 正式營運環境建議將叢集內展示用 PostgreSQL / Redis 零改碼（僅改 `ConfigMap` 與 `Secret`）切換至 Amazon RDS PostgreSQL (Multi-AZ) 與 Amazon ElastiCache for Redis，並搭配 Private Subnet + NAT Gateway + ACM HTTPS 憑證。

---

## 2. 前置需求

- 已安裝並驗證：`aws` CLI、`docker`、`kubectl`、`eksctl`、`helm`
- 環境變數準備（以下以 PowerShell / Bash 通用變數示意）：

```bash
export AWS_REGION=us-east-1
export AWS_ACCOUNT_ID=$(aws sts get-caller-identity --query Account --output text)
export ECR_REPO=spin-the-wheel
export IMAGE_TAG=$(git rev-parse --short HEAD)
export ECR_URI="${AWS_ACCOUNT_ID}.dkr.ecr.${AWS_REGION}.amazonaws.com/${ECR_REPO}:${IMAGE_TAG}"
```

---

## 3. 部署步驟

### 步驟 1：建立私有 ECR Repository 並推送 `linux/amd64` Image

```bash
aws ecr create-repository \
  --repository-name "${ECR_REPO}" \
  --region "${AWS_REGION}" \
  --image-scanning-configuration scanOnPush=true || true

aws ecr get-login-password --region "${AWS_REGION}" | \
  docker login --username AWS --password-stdin "${AWS_ACCOUNT_ID}.dkr.ecr.${AWS_REGION}.amazonaws.com"

docker build --platform linux/amd64 -t "${ECR_URI}" .
docker push "${ECR_URI}"
```

### 步驟 2：以 `eksctl` 建立最低成本 EKS 叢集（含 OIDC 與 IRSA）

```bash
eksctl create cluster -f k8s/eks-cluster.yaml
aws eks update-kubeconfig --region "${AWS_REGION}" --name spin-the-wheel-demo
kubectl get nodes
```

### 步驟 3：安裝 AWS Load Balancer Controller 與 metrics-server

```bash
export VPC_ID=$(aws eks describe-cluster --name spin-the-wheel-demo --region "${AWS_REGION}" \
  --query "cluster.resourcesVpcConfig.vpcId" --output text)

helm repo add eks https://aws.github.io/eks-charts
helm repo update

helm upgrade --install aws-load-balancer-controller eks/aws-load-balancer-controller \
  -n kube-system \
  --set clusterName=spin-the-wheel-demo \
  --set serviceAccount.create=false \
  --set serviceAccount.name=aws-load-balancer-controller \
  --set region="${AWS_REGION}" \
  --set vpcId="${VPC_ID}"

kubectl apply -f https://github.com/kubernetes-sigs/metrics-server/releases/latest/download/components.yaml
```

### 步驟 4：建立 Namespace 並動態注入 Kubernetes Secret（絕不寫進 Git）

```bash
kubectl apply -f k8s/namespace.yaml

kubectl -n spin-the-wheel create secret generic spin-the-wheel-secret \
  --from-literal=POSTGRES_PASSWORD="<STRONG_DB_PASSWORD>" \
  --from-literal=REDIS_PASSWORD="<STRONG_REDIS_PASSWORD>" \
  --from-literal=JWT_SECRET="<RANDOM_SECRET_AT_LEAST_32_BYTES>" \
  --from-literal=BOOTSTRAP_ADMIN_USERNAME="admin" \
  --from-literal=BOOTSTRAP_ADMIN_PASSWORD="<STRONG_ADMIN_PASSWORD>"
```

### 步驟 5：部署應用與 ALB Ingress 並指派 ECR Image

```bash
kubectl apply -k k8s/
kubectl -n spin-the-wheel set image deployment/spin-the-wheel spin-the-wheel="${ECR_URI}"
kubectl -n spin-the-wheel rollout status deployment/spin-the-wheel --timeout=300s
```

### 步驟 6：取得 ALB 公開網址並驗證健康檢查與端對端流程

```bash
kubectl -n spin-the-wheel get pods,svc,hpa,ingress
export ALB_DNS=$(kubectl -n spin-the-wheel get ingress spin-the-wheel-ingress \
  -o jsonpath='{.status.loadBalancer.ingress[0].hostname}')

echo "Public URL: http://${ALB_DNS}"
curl -i "http://${ALB_DNS}/actuator/health/readiness"
curl -i "http://${ALB_DNS}/swagger-ui/index.html"
```

---

## 4. 完整清除資源步驟（避免持續計費）

> [!CAUTION]
> **必須先刪除 Ingress** 讓 AWS Load Balancer Controller 自動釋放 ALB 與 Target Group，再刪除 EKS 叢集，否則 VPC 內會殘留 orphan ALB 導致 CloudFormation 刪除卡住或持續計費。

```bash
# 1. 先刪除應用與 Ingress，等待 ALB 完全移除
kubectl delete -k k8s/
kubectl delete namespace spin-the-wheel --wait=true

# 2. 刪除 EKS 叢集、Spot NodeGroup、OIDC 與 IRSA CloudFormation Stack
eksctl delete cluster --name spin-the-wheel-demo --region us-east-1 --wait

# 3. 刪除 ECR Repository（含所有推送的 Image）
aws ecr delete-repository --repository-name spin-the-wheel --region us-east-1 --force
aws ecr delete-repository --repository-name simple-calculator --region us-east-1 --force

# 4. 最終確認無殘留計費資源
aws eks list-clusters --region us-east-1
aws elbv2 describe-load-balancers --region us-east-1 --query 'LoadBalancers[].LoadBalancerName'
aws ec2 describe-nat-gateways --region us-east-1 --filter Name=state,Values=available --query 'NatGateways[].NatGatewayId'
```
