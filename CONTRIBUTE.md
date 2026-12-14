## Docker Installation
- Install Docker for your operating system
- Clone this repository and cd into it
- Create a Network
    - `docker network create kdex_network`
- Start a Postgres Database via Docker:
    - `docker run --network kdex_network --name kdex_pg -e POSTGRES_DB=kdex_db -e POSTGRES_USER=user -e POSTGRES_PASSWORD=password -v kdex_pg_data:/var/lib/postgresql -d -p 5432:5432 postgres`
- Build the Docker Image:
    - `docker build --network=host -t kdex .`
- Configure environment variables
    - `cp .env.example .env`
- Run the Docker Image:
    - `docker run --network kdex_network --name kdex_be --env-file .env -p 8080:8080 kdex`

## Docker Compose Installation
- Install Docker for your operating system
- Install Docker Compose
- Clone this repository and cd into it
- Run the Docker Compose file:
    - `docker compose -f docker-compose.dev.yml up -d`