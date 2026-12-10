# Module 4 — Running PostgreSQL with Docker

## Starting the database

I used Docker Compose to run PostgreSQL 17 for the appointments project.
The `db` service in `compose.yaml` defines the PostgreSQL image, reads the
initial database settings from `.env`, and mounts the `postgres_data` volume.
The volume keeps the database files when Compose recreates the container.

When I ran `docker compose up -d`, Docker started PostgreSQL in the
background. I then used `docker compose ps` to check the service status
and the published port.

## Connecting from IntelliJ

The port mapping `127.0.0.1:5432->5432/tcp` lets IntelliJ connect to port
5432 on my Mac. Docker forwards that connection to PostgreSQL on port 5432
inside the container.

I verified the setup in two ways. First, I ran the following query with
`psql` inside the container:

    SELECT current_database(), current_user;

It returned `appointments_db` and `appointments_user`. Then I connected
from IntelliJ IDEA Ultimate and saw `appointments_db` and its `public`
schema in the Database window. This second check confirmed that a client
on my Mac could reach the database through the published port.

## What I learned from a failed login

After the database was initialized, I changed `POSTGRES_PASSWORD` in `.env`
and tried the new password in DBeaver. PostgreSQL rejected it. The original
password still worked because PostgreSQL uses that setting to create the
user when it initializes an empty data volume. To change an existing
user's password, I need to update it in PostgreSQL itself.