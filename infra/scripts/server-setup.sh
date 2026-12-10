#!/usr/bin/env bash
# One-time setup of a fresh Ubuntu 24.04 VPS (run as root, from a copy of the repo's infra/scripts):
#   sudo bash server-setup.sh [--cloudflare-only] deploy "ssh-ed25519 AAAA... you@laptop"
# Installs Docker, rclone, firewall (22/80/443), fail2ban, automatic security updates, 2 GB swap and
# a non-root "deploy" user that logs in with an SSH key only. Password SSH login is disabled.
# --cloudflare-only: ports 80/443 accept only Cloudflare's IP ranges (cloudflare-ips.txt next to
# this script), so nobody can reach the API around Cloudflare (and around Cloudflare Access).
# Rerun with the flag at any time to apply or refresh it.
set -euo pipefail

CLOUDFLARE_ONLY=false
if [[ "${1:-}" == "--cloudflare-only" ]]; then
  CLOUDFLARE_ONLY=true
  shift
fi
DEPLOY_USER="${1:-deploy}"
SSH_PUBLIC_KEY="${2:-}"
SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"

if [[ "$(id -u)" -ne 0 ]]; then
  echo "Run as root (sudo bash $0 ...)." >&2
  exit 1
fi

echo "== Packages and automatic security updates"
export DEBIAN_FRONTEND=noninteractive
apt-get update -y
apt-get upgrade -y
apt-get install -y ca-certificates curl git ufw fail2ban unattended-upgrades rclone
dpkg-reconfigure -f noninteractive unattended-upgrades

echo "== Docker (official repository)"
if ! command -v docker >/dev/null 2>&1; then
  install -m 0755 -d /etc/apt/keyrings
  curl -fsSL https://download.docker.com/linux/ubuntu/gpg -o /etc/apt/keyrings/docker.asc
  chmod a+r /etc/apt/keyrings/docker.asc
  # shellcheck disable=SC1091
  codename="$(. /etc/os-release && echo "$VERSION_CODENAME")"
  echo "deb [arch=$(dpkg --print-architecture) signed-by=/etc/apt/keyrings/docker.asc] https://download.docker.com/linux/ubuntu $codename stable" \
    > /etc/apt/sources.list.d/docker.list
  apt-get update -y
  apt-get install -y docker-ce docker-ce-cli containerd.io docker-buildx-plugin docker-compose-plugin
fi
systemctl enable --now docker

echo "== Deploy user: $DEPLOY_USER"
if ! id "$DEPLOY_USER" >/dev/null 2>&1; then
  adduser --disabled-password --gecos "" "$DEPLOY_USER"
fi
usermod -aG docker,sudo "$DEPLOY_USER"
# sudo without a password: the user has no password (SSH key only).
echo "$DEPLOY_USER ALL=(ALL) NOPASSWD:ALL" > "/etc/sudoers.d/90-$DEPLOY_USER"
chmod 440 "/etc/sudoers.d/90-$DEPLOY_USER"
install -d -m 700 -o "$DEPLOY_USER" -g "$DEPLOY_USER" "/home/$DEPLOY_USER/.ssh"
auth_keys="/home/$DEPLOY_USER/.ssh/authorized_keys"
if [[ -n "$SSH_PUBLIC_KEY" ]]; then
  grep -qxF "$SSH_PUBLIC_KEY" "$auth_keys" 2>/dev/null || echo "$SSH_PUBLIC_KEY" >> "$auth_keys"
elif [[ -f /root/.ssh/authorized_keys ]]; then
  cat /root/.ssh/authorized_keys >> "$auth_keys"
fi
if [[ ! -s "$auth_keys" ]]; then
  echo "No SSH key for $DEPLOY_USER: pass it as the 2nd argument. Stopping before SSH lock-down." >&2
  exit 1
fi
chown "$DEPLOY_USER:$DEPLOY_USER" "$auth_keys"
chmod 600 "$auth_keys"

echo "== SSH: keys only, no root login"
# sshd uses the FIRST value it reads for each option and reads sshd_config.d/*.conf in name order,
# so "00-" wins over cloud-init's 50-cloud-init.conf (which may enable passwords).
rm -f /etc/ssh/sshd_config.d/99-propertyhub.conf
cat > /etc/ssh/sshd_config.d/00-propertyhub.conf <<'SSHD'
PasswordAuthentication no
KbdInteractiveAuthentication no
PermitRootLogin no
PubkeyAuthentication yes
SSHD
sshd -t
effective="$(sshd -T 2>/dev/null)"
if ! grep -qx 'passwordauthentication no' <<<"$effective" \
  || ! grep -qx 'permitrootlogin no' <<<"$effective"; then
  echo "sshd still allows passwords or root login; check /etc/ssh/sshd_config(.d). Not reloading." >&2
  rm -f /etc/ssh/sshd_config.d/00-propertyhub.conf
  exit 1
fi
systemctl reload ssh
grep -iE '^(passwordauthentication|permitrootlogin) ' <<<"$effective"

echo "== Firewall (ufw): 22 open; 80/443 open, or Cloudflare only with --cloudflare-only"
ufw default deny incoming
ufw default allow outgoing
ufw allow 22/tcp
cf_list="$SCRIPT_DIR/cloudflare-ips.txt"
if [[ "$CLOUDFLARE_ONLY" == true ]]; then
  [[ -f "$cf_list" ]] || { echo "Missing $cf_list" >&2; exit 1; }
  ufw delete allow 80/tcp >/dev/null 2>&1 || true
  ufw delete allow 443/tcp >/dev/null 2>&1 || true
  while read -r range; do
    ufw allow proto tcp from "$range" to any port 80,443 comment cloudflare >/dev/null
  done < <(grep -vE '^\s*(#|$)' "$cf_list")
else
  ufw allow 80/tcp
  ufw allow 443/tcp
fi
ufw --force enable

if [[ "$CLOUDFLARE_ONLY" == true ]]; then
  echo "== Docker-published 80/443: Cloudflare only"
  install -m 644 "$cf_list" /etc/propertyhub-cloudflare-ips.txt
  # Docker publishes ports through its own iptables rules, which bypass ufw: filter in
  # DOCKER-USER. Only NEW inbound connections on the public interface to 80/443 are checked, so
  # containers' own outbound HTTPS (MSG91, Razorpay, image builds) and its replies are untouched.
  # Ports are published on IPv4 only (docker-compose.prod.yml), so IPv4 rules suffice.
  cat > /usr/local/sbin/propertyhub-cloudflare-firewall.sh <<'FW'
#!/usr/bin/env bash
# Allow NEW inbound connections to Docker-published 80/443 only from Cloudflare (IPv4).
# Generated by server-setup.sh --cloudflare-only; reruns are idempotent.
set -euo pipefail
list=/etc/propertyhub-cloudflare-ips.txt
tag=propertyhub-cloudflare
ext_if="$(ip -o -4 route show to default | awk '{print $5; exit}')"
if [[ -z "$ext_if" ]]; then
  echo "No default IPv4 route: cannot find the public interface" >&2
  exit 1
fi
iptables -N PH-CLOUDFLARE 2>/dev/null || iptables -F PH-CLOUDFLARE
while read -r range; do
  iptables -A PH-CLOUDFLARE -s "$range" -j RETURN
done < <(grep -vE '^\s*(#|$)' "$list" | grep -v ':')
iptables -A PH-CLOUDFLARE -j DROP
iptables -N DOCKER-USER 2>/dev/null || true
# Remove our previous rules (tagged with a comment), then add them at the top of DOCKER-USER.
while read -r rule; do
  read -r -a args <<<"${rule/-A DOCKER-USER/-D DOCKER-USER}"
  iptables "${args[@]}"
done < <(iptables -S DOCKER-USER | grep -- "--comment $tag" || true)
for port in 443 80; do
  iptables -I DOCKER-USER -i "$ext_if" -p tcp -m conntrack --ctstate NEW --ctdir ORIGINAL \
    --ctorigdstport "$port" -m comment --comment "$tag" -j PH-CLOUDFLARE
done
iptables -I DOCKER-USER -m conntrack --ctstate ESTABLISHED,RELATED -m comment --comment "$tag" -j RETURN
FW
  chmod 755 /usr/local/sbin/propertyhub-cloudflare-firewall.sh
  cat > /etc/systemd/system/propertyhub-cloudflare-firewall.service <<'UNIT'
[Unit]
Description=PropertyHub: ports 80/443 only from Cloudflare
After=docker.service
Requires=docker.service

[Service]
Type=oneshot
ExecStart=/usr/local/sbin/propertyhub-cloudflare-firewall.sh
RemainAfterExit=yes

[Install]
WantedBy=multi-user.target
UNIT
  systemctl daemon-reload
  systemctl enable propertyhub-cloudflare-firewall.service
  systemctl restart propertyhub-cloudflare-firewall.service
fi

echo "== fail2ban (SSH)"
cat > /etc/fail2ban/jail.d/sshd.local <<'JAIL'
[sshd]
enabled = true
maxretry = 5
bantime = 1h
JAIL
systemctl enable --now fail2ban
systemctl restart fail2ban

echo "== 2 GB swap"
if ! grep -q /swapfile <<<"$(swapon --show)"; then
  fallocate -l 2G /swapfile
  chmod 600 /swapfile
  mkswap /swapfile
  swapon /swapfile
  grep -q '^/swapfile' /etc/fstab || echo '/swapfile none swap sw 0 0' >> /etc/fstab
fi
sysctl -w vm.swappiness=10 >/dev/null
echo 'vm.swappiness=10' > /etc/sysctl.d/99-propertyhub.conf

echo "== Backup directory"
install -d -m 750 -o "$DEPLOY_USER" -g "$DEPLOY_USER" /var/backups/propertyhub

echo
echo "Done. Docker publishes ports 80/443 itself; MySQL and the backend are not published."
if [[ "$CLOUDFLARE_ONLY" == true ]]; then
  echo "Ports 80/443 accept only Cloudflare (propertyhub-cloudflare-firewall.service)."
fi
echo "Next: log in as '$DEPLOY_USER' in a NEW terminal (keep this one open until it works):"
echo "  ssh $DEPLOY_USER@<server-ip>"
