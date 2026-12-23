# Ledger Core — HTTP Requests (`dev` profile)

The `curl` scripts in this directory run against the fixed UUIDs defined in `db/seed-dev/R__seed_dev.sql`.

## Prerequisites
```bash
docker compose down -v && docker compose up -d
./mvnw spring-boot:run -Dspring-boot.run.profiles=dev
