## crontab定时任务

# 查看
crontab -l

# 编辑
crontab -e
比如加入 */1 * * * * date >> ~/time.log 每分钟写入时间到time.log

# 删除
crontab -r

