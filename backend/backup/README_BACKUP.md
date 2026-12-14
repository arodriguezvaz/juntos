# Backup nocturno a Cloudflare R2

1. En Cloudflare Dashboard → **R2 Object Storage**:
   - Crea un bucket privado (por ejemplo `juntos-backup`).
   - Ve a **Manage R2 API Tokens** → crea un token con permisos **Object Read & Write** sobre ese bucket y guarda `Access Key ID`, `Secret Access Key` y tu `Account ID`.

2. En el servidor OCI:
   ```bash
   sudo apt-get update && sudo apt-get install -y rclone
   mkdir -p ~/.config/rclone
   cp ~/juntos/backup/rclone.conf.example ~/.config/rclone/rclone.conf
   chmod 600 ~/.config/rclone/rclone.conf
   nano ~/.config/rclone/rclone.conf   # rellena tus claves y Account ID
   chmod +x ~/juntos/backup/backup_to_r2.sh
   ```

   > Alternativa sin `rclone.conf`: define `R2_ACCESS_KEY_ID`, `R2_SECRET_ACCESS_KEY` y `R2_ENDPOINT` en `~/juntos/.env`; `backup_to_r2.sh` configura el remoto `r2` automáticamente.

3. Probar manualmente:
   ```bash
   ~/juntos/backup/backup_to_r2.sh
   rclone ls r2:juntos-backup
   ```

4. Programar cron nocturno a las 04:15 (`crontab -e`):
   ```cron
   15 4 * * * /home/ubuntu/juntos/backup/backup_to_r2.sh >> /home/ubuntu/juntos/backup.log 2>&1
   ```
