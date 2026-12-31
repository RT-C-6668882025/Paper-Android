#!/usr/bin/env bash
# Upgrade only the Paper systemd deployment. Never change nginx or WordTok.
set -euo pipefail
umask 077
cd "$(dirname "$0")"
unit=paper-relay.service
file=/opt/paper-relay/relay.mjs
data=/var/lib/paper-relay/books.json
if [[ $EUID != 0 ]]; then echo '请用 sudo bash upgrade.sh'; exit 1; fi
systemctl is-active --quiet "$unit"
[[ -f "$file" && ! -L "$file" ]] || { echo '非标准安装路径，未修改'; exit 1; }
pid=$(systemctl show "$unit" -p MainPID --value)
grep -Fxqz "$file" "/proc/$pid/cmdline" || { echo '服务路径不匹配，未修改'; exit 1; }
node=$(readlink -f "/proc/$pid/exe")
envval() { tr '\0' '\n' < "/proc/$pid/environ" | sed -n "s/^$1=//p"; }
port=$(envval PORT)
port=${port:-8789}
[[ $port =~ ^[0-9]+$ ]] || exit 1
configured=$(envval PAPER_DATA_FILE)
[[ "$configured" == "$data" ]] || { echo '数据目录与标准配置不同，未修改'; exit 1; }
"$node" --check relay.mjs
"$node" --test test.mjs
backup=$(mktemp -d /var/backups/paper-relay.XXXXXXXX)
cp -p "$file" "$backup/relay.mjs"
echo "备份目录 $backup"
rollback() {
  trap - ERR INT TERM
  echo '验证失败，正在恢复旧程序'
  install -m 0644 "$backup/relay.mjs" "$file"
  systemctl restart "$unit"
  exit 1
}
trap rollback ERR INT TERM
systemctl stop "$unit"
if [[ -f "$data" ]]; then cp -p "$data" "$backup/books.json"; fi
install -m 0644 relay.mjs "$file"
systemctl start "$unit"
curl -fsS --retry 5 --retry-connrefused --max-time 5 "http://127.0.0.1:$port/health" | grep -F '"devicePairing":true' | grep -F '"catalogVersion":25'
trap - ERR INT TERM
echo '本机升级成功，检查公网反代'
curl -fsS --max-time 12 https://paper.wordrelay.dpdns.org:8445/health | grep -F '"devicePairing":true' | grep -F '"catalogVersion":25'
