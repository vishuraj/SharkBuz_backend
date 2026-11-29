#!/usr/bin/env bash
# One-time preparation of the Oracle Cloud (Ubuntu) instance for the SharkBuz GitHub Actions pipelines.
# Run as an admin user with sudo (e.g. `ubuntu`), NOT from GitHub Actions:
#
#   scp -i ~/.ssh/oci-finbridge.key deploy/bootstrap-server.sh deploy/nginx-sharkbuz.conf ubuntu@<HOST>:/tmp/
#   ssh -i ~/.ssh/oci-finbridge.key ubuntu@<HOST> "bash /tmp/bootstrap-server.sh <deploy-user> <domain> <email>"
#
# <deploy-user> is the account GitHub Actions logs in as (secret OCI_USER). It gets write access to the
# release folders and passwordless sudo for exactly two commands: restarting and reading logs of the service.
# Re-running is safe: secrets are generated once and never overwritten.
set -euo pipefail
DEPLOY_USER="${1:?usage: bootstrap-server.sh <deploy-user> [domain] [email]}"
DOMAIN="${2:-finbridge.qrconnect360.com}"
EMAIL="${3:-}"
APP_PORT=8081

echo "==> Packages: Java 17, Nginx, Certbot"
sudo apt-get update -qq
sudo DEBIAN_FRONTEND=noninteractive apt-get install -y -qq openjdk-17-jre-headless nginx certbot python3-certbot-nginx curl >/dev/null

echo "==> Users and folders"
id "$DEPLOY_USER" >/dev/null 2>&1 || { echo "Deploy user $DEPLOY_USER does not exist"; exit 1; }
id sharkbuz >/dev/null 2>&1 || sudo useradd --system --home /opt/sharkbuz --shell /usr/sbin/nologin sharkbuz
sudo mkdir -p /opt/sharkbuz/releases /var/www/sharkbuz/releases /var/lib/sharkbuz/uploads /etc/sharkbuz
sudo chown -R "$DEPLOY_USER":"$DEPLOY_USER" /opt/sharkbuz /var/www/sharkbuz
sudo chmod 755 /opt/sharkbuz /opt/sharkbuz/releases /var/www/sharkbuz
sudo chown -R sharkbuz:sharkbuz /var/lib/sharkbuz

echo "==> Runtime secrets (/etc/sharkbuz/sharkbuz.env, root-only)"
if [ ! -f /etc/sharkbuz/sharkbuz.env ]; then
  sudo tee /etc/sharkbuz/sharkbuz.env >/dev/null <<EOF
SERVER_PORT=${APP_PORT}
SERVER_ADDRESS=127.0.0.1
SERVER_FORWARD_HEADERS_STRATEGY=framework
SPRING_DATASOURCE_URL=jdbc:h2:file:/var/lib/sharkbuz/sharkbuz;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH
SHARKBUZ_STORAGE_ROOT=/var/lib/sharkbuz/uploads
SHARKBUZ_SECURITY_CORS_ORIGINS=https://${DOMAIN}
SHARKBUZ_JWT_SECRET=$(openssl rand -base64 48 | tr -d '\n')
SHARKBUZ_ASSET_SECRET=$(openssl rand -hex 32)
SHARKBUZ_PAYMENT_WEBHOOK_SECRET=$(openssl rand -hex 32)
SHARKBUZ_PARTNER_WEBHOOK_SECRET=$(openssl rand -hex 32)
SHARKBUZ_SHIPPING_WEBHOOK_SECRET=$(openssl rand -hex 32)
EOF
  sudo chmod 600 /etc/sharkbuz/sharkbuz.env
fi

echo "==> systemd service (runs /opt/sharkbuz/current.jar, switched by the pipeline)"
sudo tee /etc/systemd/system/sharkbuz.service >/dev/null <<'EOF'
[Unit]
Description=SharkBuz API (Spring Boot)
After=network.target

[Service]
User=sharkbuz
Group=sharkbuz
WorkingDirectory=/var/lib/sharkbuz
EnvironmentFile=/etc/sharkbuz/sharkbuz.env
ExecStart=/usr/bin/java -Xms256m -Xmx768m -jar /opt/sharkbuz/current.jar
SuccessExitStatus=143
Restart=on-failure
RestartSec=5
NoNewPrivileges=true
ProtectSystem=full
PrivateTmp=true

[Install]
WantedBy=multi-user.target
EOF
sudo systemctl daemon-reload
sudo systemctl enable sharkbuz >/dev/null

echo "==> Least-privilege sudo for the deploy user"
sudo tee /etc/sudoers.d/sharkbuz-deploy >/dev/null <<EOF
${DEPLOY_USER} ALL=(root) NOPASSWD: /usr/bin/systemctl restart sharkbuz, /usr/bin/journalctl -u sharkbuz -n 80 --no-pager
EOF
sudo chmod 440 /etc/sudoers.d/sharkbuz-deploy
sudo visudo -cf /etc/sudoers.d/sharkbuz-deploy

echo "==> Nginx site for ${DOMAIN}"
sed "s/__DOMAIN__/${DOMAIN}/g; s/__APP_PORT__/${APP_PORT}/g" /tmp/nginx-sharkbuz.conf | sudo tee /etc/nginx/sites-available/sharkbuz >/dev/null
sudo ln -sf /etc/nginx/sites-available/sharkbuz /etc/nginx/sites-enabled/sharkbuz
sudo nginx -t && sudo systemctl reload nginx

echo "==> Host firewall (Oracle Ubuntu images block 80/443 in iptables by default)"
for p in 80 443; do
  sudo iptables -C INPUT -p tcp --dport $p -j ACCEPT 2>/dev/null || sudo iptables -I INPUT 5 -p tcp --dport $p -j ACCEPT
done
command -v netfilter-persistent >/dev/null && sudo netfilter-persistent save >/dev/null || true

if [ -n "$EMAIL" ] && [ ! -d "/etc/letsencrypt/live/${DOMAIN}" ]; then
  echo "==> HTTPS certificate"
  sudo certbot --nginx -d "$DOMAIN" --non-interactive --agree-tos -m "$EMAIL" --redirect
fi

echo "Bootstrap complete. Merge develop -> master in both repos to deploy."
