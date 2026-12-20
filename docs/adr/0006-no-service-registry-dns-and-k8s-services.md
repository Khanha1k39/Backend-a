# 0006 — No Service Registry (Docker DNS and Kubernetes Services)

- **Status**: Accepted
- **Date**: 2026-12-18

## Context and Problem Statement

Microservices must discover each other's endpoints (`api-gateway` → all services, `cinema-service` → `movie-service`, `booking-service` → `cinema-service` gRPC). Traditional Spring Cloud tutorials often introduce Netflix Eureka or HashiCorp Consul as a client-side service registry.

Should we deploy a dedicated service registry (Eureka/Consul) or rely on platform-native DNS service discovery?

## Decision Drivers

- Avoid running an extra stateful/JVM control-plane service (`eureka-server`) when both Docker Compose and Kubernetes already provide built-in service discovery and load balancing.
- Keep local memory consumption low and Kubernetes manifests idiomatic.
- Support environment-variable-driven endpoint configuration (`MOVIE_SERVICE_URL`, `CINEMA_GRPC_HOST`, etc.) with `localhost` defaults for running a single service outside containers.

## Considered Options

1. **Spring Cloud Netflix Eureka** (client-side discovery + Spring Cloud LoadBalancer).
2. **HashiCorp Consul** (service catalog + KV).
3. **Platform-Native DNS Discovery** (Docker Compose embedded DNS locally; Kubernetes `ClusterIP` Services + CoreDNS in Minikube/EKS).

## Decision Outcome

Chosen option: **No dedicated service registry — rely on Docker DNS locally and Kubernetes `ClusterIP` Services in Kubernetes**.

Every service declares stable short names (`movie-service`, `cinema-service`, `booking-service`, `payment-service`, `notification-service`, `api-gateway`) that match across `docker-compose.yml` and `infra/helm/cinema/`.

### Consequences

- **Good**: Zero extra infrastructure to deploy, monitor, secure, or tune (saves ~350–512 MB RAM locally and eliminates Eureka registration lag/split-brain issues).
- **Good**: Works identically for HTTP, WebSocket, and gRPC endpoints via standard DNS names.
- **Good**: Kubernetes `readinessProbe` (`/actuator/health/readiness`) automatically removes unhealthy pods from Service endpoints without a separate heartbeat mechanism.
- **Bad**: Standard Kubernetes `ClusterIP` Services perform L4 (connection-level) load balancing, which can cause sticky HTTP/2 gRPC connections to a single pod under scale-up; for high-scale production gRPC workloads, a headless Service (`clusterIP: None`) with client-side round-robin DNS or a service mesh (Linkerd/Istio) can be adopted without changing application contracts.
