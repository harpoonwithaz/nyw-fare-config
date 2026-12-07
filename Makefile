.PHONY: nyw-fare-config-db nyw-fare-config-db-stop nyw-fare-config-db-reset nyw-fare-config-db-psql

# Start PostgreSQL 16 on port 5433 and run docker/postgres/init/01-seed-users.sql on first boot
nyw-fare-config-db:
	docker compose up -d --wait

# Stop the local PostgreSQL container without deleting stored users, drafts, or alerts
nyw-fare-config-db-stop:
	docker compose stop

# Wipe the local PostgreSQL volume and re-initialize from 01-seed-users.sql
nyw-fare-config-db-reset:
	docker compose down -v && docker compose up -d --wait

# Open an interactive psql shell inside the nyw-fare-config-db container
nyw-fare-config-db-psql:
	docker compose exec db psql -U postgres -d nyw_fare_config