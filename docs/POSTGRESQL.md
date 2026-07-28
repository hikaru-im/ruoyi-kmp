# PostgreSQL Local Setup

本地后端默认使用 PostgreSQL，初始化脚本已经从参考工程迁移到 `database/postgresql`。

```bash
createdb -h <host> -p 5432 -U <username> ruoyi_kmp
psql -h <host> -p 5432 -U <username> -d ruoyi_kmp \
  -f backend/database/postgresql/ruoyi-vue-pro.sql
psql -h <host> -p 5432 -U <username> -d ruoyi_kmp \
  -f backend/database/postgresql/member/member.sql
psql -h <host> -p 5432 -U <username> -d ruoyi_kmp \
  -f backend/database/postgresql/mp/mp.sql
psql -h <host> -p 5432 -U <username> -d ruoyi_kmp \
  -f backend/database/postgresql/pay/pay.sql
psql -h <host> -p 5432 -U <username> -d ruoyi_kmp \
  -f backend/database/postgresql/quartz.sql
```

完整基线和三个模块脚本会删除并重建各自管理的表，仅用于空数据库初始化或明确允许覆盖的环境。

使用环境变量启动：

```bash
export DB_URL='jdbc:postgresql://<host>:5432/ruoyi_kmp'
export DB_USERNAME='<username>'
export DB_PASSWORD='<password>'
export SPRING_PROFILES_ACTIVE=local
./kotlin run -m server
```

需要执行 PostgreSQL 集成测试时额外设置：

```bash
POSTGRESQL_INTEGRATION_URL="$DB_URL" \
POSTGRESQL_INTEGRATION_USERNAME="$DB_USERNAME" \
POSTGRESQL_INTEGRATION_PASSWORD="$DB_PASSWORD" \
./kotlin test -m framework
```
