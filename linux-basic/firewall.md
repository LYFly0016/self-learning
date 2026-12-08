## ubuntu使用ufw
sudo ufw status

# 允许ssh
sudo ufw allow ssh

# 开启
sudo ufw enable

# 查看
sudo ufw status verbose

# 开放TCP 80端口
sudo ufw allow 80

# 删除
sudo ufw delete allow 80

