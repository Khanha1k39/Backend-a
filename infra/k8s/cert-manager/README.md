# cert-manager TLS Setup

Install cert-manager in your Kubernetes cluster:

```bash
helm repo add jetstack https://charts.jetstack.io
helm repo update
helm upgrade --install cert-manager jetstack/cert-manager \
  --namespace cert-manager --create-namespace \
  --set crds.enabled=true
```

Apply the desired `ClusterIssuer`:

- **Local / Minikube (self-signed CA)**:
  ```bash
  kubectl apply -f infra/k8s/cert-manager/cluster-issuer-selfsigned.yaml
  helm upgrade --install cinema infra/helm/cinema -n cinema \
    -f infra/helm/cinema/values-local.yaml \
    --set ingress.tls.enabled=true \
    --set ingress.tls.clusterIssuer=cinema-selfsigned
  ```

- **Staging / Production (Let's Encrypt)**:
  Update `email` in `cluster-issuer-letsencrypt.yaml`, then:
  ```bash
  kubectl apply -f infra/k8s/cert-manager/cluster-issuer-letsencrypt.yaml
  helm upgrade --install cinema infra/helm/cinema -n cinema \
    --set ingress.frontendHost=cinema.example.com \
    --set ingress.apiHost=api.cinema.example.com \
    --set ingress.tls.enabled=true \
    --set ingress.tls.clusterIssuer=letsencrypt-prod
  ```
