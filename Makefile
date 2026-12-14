.PHONY: verify test run up down

verify: ## compila e roda toda a suíte (unitários + integração + Kafka embutido)
	mvn -B verify

test:
	mvn -B test

run: ## sobe a aplicação (requer docker compose up -d antes)
	mvn spring-boot:run

up: ## PostgreSQL + Kafka + GhostTrace
	docker compose up -d --build

down:
	docker compose down
