# ⚙️ POS System – Spring Boot Enterprise Backend API

[![Java 17 / JRE 21](https://img.shields.io/badge/Java-17_/_JRE_21-ED8B00?logo=openjdk&logoColor=white)](https://www.oracle.com/java/)
[![Spring Boot](https://img.shields.io/badge/Spring_Boot-3.4.5-6DB33F?logo=springboot&logoColor=white)](https://spring.io/projects/spring-boot)
[![Spring Security](https://img.shields.io/badge/Spring_Security-6.x-6DB33F?logo=springsecurity&logoColor=white)](https://spring.io/projects/spring-security)
[![MySQL](https://img.shields.io/badge/MySQL-8.0-4479A1?logo=mysql&logoColor=white)](https://www.mysql.com/)
[![Redis](https://img.shields.io/badge/Redis-7-DC382D?logo=redis&logoColor=white)](https://redis.io/)
[![Flyway](https://img.shields.io/badge/Flyway-V1--V11-CC0202?logo=flyway&logoColor=white)](https://flywaydb.org/)
[![Swagger / OpenAPI 3](https://img.shields.io/badge/OpenAPI-Swagger_UI-85EA2D?logo=swagger&logoColor=black)](https://swagger.io/)
[![Docker](https://img.shields.io/badge/Docker-Ready-2496ED?logo=docker&logoColor=white)](https://www.docker.com/)

> Enterprise-grade RESTful & WebSocket backend for a Coffee & Retail **Point of Sale (POS)** system. Built on **Spring Boot 3.4.5** and **Java 17** (Docker runtime **Eclipse Temurin 21 JRE**), featuring **BOM Recipe Inventory**, **Auto-Reorder Procurement**, **Multi-Terminal Shift Reconciliation**, **Loyalty Anti-Fraud**, **Transactional Outbox + STOMP Realtime**, **Redis Distributed Rate Limiting**, and **AI Store Assistant**.

---

## 📌 Table of Contents

- [🚀 Overview](#-overview)
- [🖼️ Demo Screenshots (Chỗ chèn ảnh)](#️-demo-screenshots-chỗ-chèn-ảnh)
- [✨ Core Features & Modules](#-core-features--modules)
- [🏗️ System Architecture & Resilience](#️-system-architecture--resilience)
- [📊 Database & Flyway Migrations (V1–V11)](#-database--flyway-migrations-v1v11)
- [🛠️ Tech Stack](#️-tech-stack)
- [⚙️ Environment Variables](#️-environment-variables)
- [🚀 Getting Started (Local)](#-getting-started-local)
- [🧪 Running Tests](#-running-tests)
- [🐳 Docker & Production](#-docker--production)
- [🔗 Connected Repositories](#-connected-repositories)

---

## 🚀 Overview

This backend powers real-time counter transactions, multi-terminal cashier shifts, ingredient-level BOM stock tracking, and executive BI dashboards with production-hardened concurrency and security controls:

- **Pessimistic & Optimistic Concurrency Control:** Row-level locks (`PESSIMISTIC_WRITE`) on orders, payments, inventory, and import orders plus JPA `@Version` optimistic locking.
- **Strict Terminal & Shift Guarding:** Enforces active shift & terminal session ownership (`PosTerminalSession`) before checkout and cash drawer operations.
- **Transactional Outbox & Realtime STOMP:** Guarantees reliable event delivery (`OutboxProcessor` with ordering tie-breaker) and pushes live updates over WebSocket (`/ws/pos`).
- **Resilient Caching & Rate Limiting:** Redis cache with fail-fast `RedisCircuitBreaker` (single-probe `HALF-OPEN` gate) + Lua-backed `DistributedRateLimiterService` (with local bucket fallback).

---

## 🖼️ Demo Screenshots (Chỗ chèn ảnh)

### 1. Đăng nhập & Phân quyền RBAC (`ADMIN` / `MANAGE` / `EMPLOYEE`)

<img width="1918" height="962" alt="Screenshot 2026-12-08 233718" src="https://github.com/user-attachments/assets/520f6c84-4466-4b1f-886f-f81233d9c195" />

### 2. Màn hình bán hàng POS

<img width="1918" height="964" alt="Screenshot 2026-12-08 234431" src="https://github.com/user-attachments/assets/a4e8c410-b382-4743-8dad-cb80f39beb83" />

### 3. Thanh toán đa phương thức & Mã VietQR Ngân hàng

<img width="1911" height="960" alt="Screenshot 2026-12-08 234537" src="https://github.com/user-attachments/assets/8d36de46-1efa-4c81-8650-e9fbf99a4006" />

### 4. Kết toán ca & Lịch sử giao ca (Manager / Cashier)

<img width="1915" height="960" alt="Screenshot 2026-12-08 234617" src="https://github.com/user-attachments/assets/79da4ce3-69ce-452a-8db1-5491c47e5f88" />


### 5. Hoàn trả hàng & in hóa đơn 

<img width="1919" height="964" alt="image" src="https://github.com/user-attachments/assets/089ff3e5-3c6b-484d-964e-6df96840caf9" />

### 6. Quản lý kho, Nhập hàng & Đề xuất đặt hàng tự động (Auto-Reorder)

<img width="1916" height="961" alt="Screenshot 2026-12-08 234810" src="https://github.com/user-attachments/assets/2dde6191-4fd1-48f5-945e-a45349bd072f" />
<img width="1919" height="960" alt="Screenshot 2026-12-08 234939" src="https://github.com/user-attachments/assets/5e16ad7e-395a-4b77-917c-9b9bf459c7c1" />
<img width="1918" height="962" alt="Screenshot 2026-12-08 234924" src="https://github.com/user-attachments/assets/139db2b5-7eb3-475d-a89b-485710179878" />




### 7. Dashboard Báo cáo doanh thu & Trợ lý AI

<img width="1910" height="1736" alt="screencapture-localhost-5173-dashboard-home-2026-12-08-23_51_41" src="https://github.com/user-attachments/assets/6cf38de2-8593-4e74-a43b-5faa14d31ccf" />
<img width="1913" height="965" alt="Screenshot 2026-12-08 235208" src="https://github.com/user-attachments/assets/d5781e0d-2a94-4ec7-8b39-6c5f4151f625" />

---

## ✨ Core Features & Modules

1. **Order Processing & POS Terminal (`/orders`)**
   - Supports `PENDING`, `HOLD`, `PAID`, and `CANCELED` states; automatic terminal resolution from active shift.
   - Prevents mutating canceled orders or deleting orders with existing payment records.
2. **Payments, VietQR/VNPay/MoMo Webhooks & Refunds (`/payments`)**
   - Idempotent checkout (`Idempotency-Key`) supporting `CASH`, `BANK_TRANSFER` (VietQR), `MOMO`, `CREDIT_CARD`.
   - Webhook IPN endpoints (`/payments/webhook/vietqr`, `/vnpay`, `/momo`) with HMAC signature verification (`WebhookSignatureVerifier`) and gateway status validation.
   - Item-level partial/full refunds tracked in the `payment_refund` ledger (`PaymentRefund`), restoring product & ingredient stock and adjusting loyalty points safely.
3. **BOM Recipes & Inventory (`Product`, `ProductRecipe`, `StockMovement`)**
   - Supports `READY_TO_SELL`, `PREPARED` (computed available servings from BOM ingredients), and `INGREDIENT` (fractional consumption tracking).
4. **Supplier Procurement & Auto-Reorder (`/import-orders`)**
   - Scans low-stock items, computes suggested reorder quantities excluding pending/in-transit stock, generates `DRAFT` import orders, supports partial/full receiving, and exports sanitized Excel sheets.
5. **Shift Lifecycle & Terminal Sessions (`/shifts`)**
   - Tracks opening cash, cash sales, cash drawer denominations (`note500k`–`note1k`), cash refunds (`PaymentRefund`), discrepancy calculation, and PDF/HTML shift reports.
6. **Loyalty & Fraud Safeguards**
   - Point redemption (`FLOOR` rounding), automatic tier upgrades (`NONE` → `SILVER` → `GOLD` → `PLATINUM`), self-loyalty & phone velocity fraud detection.
7. **AI Store Assistant (`/ai`)**
   - Natural-language store Q&A and analytics with enforced daily & monthly token quotas per user.

---

## 🏗️ System Architecture & Resilience

```text
Client (React + Vite / Nginx)
   ├── REST (HTTPS) ──▶ RateLimitingFilter (Redis Lua + IP/User tiers)
   │                        └──▶ Spring Security 6 (JWT Nimbus + RBAC + pwd_ts check)
   │                                 └──▶ Controllers ──▶ Services (@Transactional + Locks)
   │                                                          ├──▶ MySQL 8.0 (HikariCP + Flyway V1..V11)
   │                                                          ├──▶ Redis 7 (Cache + CircuitBreaker)
   │                                                          └──▶ OutboxEvent ──▶ OutboxProcessor (Local / Kafka)
   └── WebSocket (STOMP /ws/pos) ──▶ WebSocketAuthInterceptor (Staff-only CONNECT/SUBSCRIBE/SEND)
```

---

## 📊 Database & Flyway Migrations (V1–V11)

All schema changes are versioned in `src/main/resources/db/migration/`:
- `V1`–`V6`: Core POS schema (`user`, `role`, `product`, `orders`, `payment`, `shift`, `discount`, `import_order`).
- `V7`–`V10`: AI Assistant tables, BOM recipes (`product_recipe`, `stock_movement`), auto-reorder settings, outbox & webhook audit tables.
- `V11__audit_schema_fixes_and_indexes.sql`: Adds `payment_refund` ledger + backfill, `@Version` columns (`payment`, `import_order`, `import_order_detail`, `shift`), `discount.manually_disabled`, `order_detail.consumed_ingredients_json`, outbox/webhook alignments, and 10 performance indexes.

---

## 🛠️ Tech Stack

- **Core:** Java 17, Spring Boot 3.4.5 (Web, Data JPA, Validation, Security, OAuth2 Resource Server, WebSocket, Mail, Actuator)
- **Database & Cache:** MySQL 8.0, Flyway, Redis 7, H2 (tests)
- **Messaging & Docs:** Spring Kafka (optional transport), SpringDoc OpenAPI / Swagger UI
- **Utilities:** MapStruct `1.5.5.Final`, Lombok, OpenPDF, Apache POI, Cloudinary SDK, Micrometer + OpenTelemetry

---

## ⚙️ Environment Variables

| Variable | Description | Example / Default |
|---|---|---|
| `DBMS_URL` | MySQL JDBC connection URL | `jdbc:mysql://localhost:3306/backend` |
| `DBMS_USERNAME` / `DBMS_PASSWORD` | MySQL credentials | `root` / `...` |
| `JWT_SIGNER_KEY` | HS512 JWT signing secret (min 64 chars) | `<secret>` |
| `REDIS_HOST` / `REDIS_PORT` | Redis host & port | `localhost` / `6379` |
| `WEBHOOK_SECRET` | Production HMAC secret (required in `prod`) | `<secret>` |
| `CLOUDINARY_CLOUD_NAME`, `API_KEY`, `API_SECRET` | Product image upload | `<cloudinary>` |
| `MAIL_HOST`, `MAIL_USERNAME`, `MAIL_PASSWORD` | SMTP alert emails | `smtp.gmail.com` |

---

## 🚀 Getting Started (Local)

1. Ensure **Java 17**, **MySQL 8.0**, and **Redis** are running.
2. Create `backend/.env` or configure environment variables.
3. Run the application:
```bash
cd backend
./mvnw spring-boot:run
```
4. Swagger UI: `http://localhost:8080/backend/swagger-ui/index.html`

---

## 🧪 Running Tests

```bash
cd backend
./mvnw clean test
```

---

## 🐳 Docker & Production

Multi-stage build in `backend/Dockerfile` (`maven:3.9.9-amazoncorretto-17` build → `eclipse-temurin:21-jre-alpine` non-root runtime):
```bash
docker build -t pos-backend:latest ./backend
```

---

## 🔗 Connected Repositories

- **Backend:** [StorePosSystem](https://github.com/TranVanDang811/StorePosSystem)
- **Frontend:** [Interface-Frontend-Pos](https://github.com/TranVanDang811/Interface-Frontend-Pos)
