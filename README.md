# SharkBuz Backend

[![CI](https://github.com/vishuraj/SharkBuz_backend/actions/workflows/ci.yml/badge.svg?branch=develop)](https://github.com/vishuraj/SharkBuz_backend/actions/workflows/ci.yml) [![Deploy](https://github.com/vishuraj/SharkBuz_backend/actions/workflows/deploy.yml/badge.svg?branch=master)](https://github.com/vishuraj/SharkBuz_backend/actions/workflows/deploy.yml)

This is the Spring Boot (Java 17) API for the SharkBuz print-on-demand platform: catalogue, design validation, pricing, cart, orders, payments, production, shipping, support and the admin APIs. The React frontend lives in [SharkBuz_frontend](https://github.com/vishuraj/SharkBuz_frontend).

## Run locally

```bash
./mvnw spring-boot:run        # http://localhost:8080, H2 database in ./data, demo data seeded
./mvnw test
```

API documentation is at http://localhost:8080/swagger-ui.html. To run on PostgreSQL, use the `postgres` profile and the `SHARKBUZ_DB_*` environment variables.

## Branches and deployment

| Branch | Purpose | GitHub Actions |
|---|---|---|
| `develop` | Feature commits and pushes | `CI` builds and tests |
| `master` | Release branch. Merge `develop` into it with a pull request. | `CI` runs on the pull request; `Deploy to Oracle Cloud` runs on merge |

The deploy workflow does the following:

1. Builds and tests the jar.
2. Uploads it to `/opt/sharkbuz/releases/` on the Oracle Cloud instance.
3. Points `/opt/sharkbuz/current.jar` at the new release.
4. Restarts the `sharkbuz` service.
5. Checks `/actuator/health`. If the check fails, it rolls back to the previous release automatically.

### Repository secrets

Set these under Settings → Secrets and variables → Actions. They are the same names the FinBridge pipeline uses.

| Secret | Value |
|---|---|
| `OCI_HOST` | Public IP or hostname of the instance |
| `OCI_USER` | Deploy user GitHub Actions logs in as |
| `OCI_SSH_PRIVATE_KEY` | Private key for that user (its public key must be in the user's `authorized_keys`) |
| `OCI_SSH_KNOWN_HOSTS` | Output of `ssh-keyscan <host>`, used to verify the server |

### One-time server setup

Run this once, as an admin user with sudo:

```bash
scp deploy/bootstrap-server.sh deploy/nginx-sharkbuz.conf ubuntu@<HOST>:/tmp/
ssh ubuntu@<HOST> "bash /tmp/bootstrap-server.sh <deploy-user> finbridge.qrconnect360.com <email-for-letsencrypt>"
```

The script does the following:

- Installs Java 17, Nginx and Certbot.
- Generates runtime secrets in `/etc/sharkbuz/sharkbuz.env` (readable by root only).
- Creates the `sharkbuz` systemd service, which listens on 127.0.0.1:8081.
- Gives the deploy user passwordless sudo for exactly two commands: restarting the service and reading its log.
- Configures Nginx so `/` serves the SPA from `/var/www/sharkbuz/current` and `/api` goes to the service.
- Opens ports 80 and 443.
- Issues the HTTPS certificate.

The instance's Oracle Cloud security list must also allow inbound TCP 22, 80 and 443.
