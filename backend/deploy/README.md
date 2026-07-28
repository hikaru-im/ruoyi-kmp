# Deployment

构建后端可执行 JAR：

```bash
./kotlin package -m server -f executable-jar
```

产物位于 `build/tasks/_server_executableJarJvm/server-jvm-executable.jar`。

启动 PostgreSQL、Redis、RabbitMQ 和后端：

```bash
docker compose -f deploy/compose.yaml up --build
```

后端默认监听 `http://localhost:48080`，Swagger UI 位于
`http://localhost:48080/swagger-ui`。Compose 中的账号仅用于本地开发，生产环境必须通过
环境变量或密钥管理系统覆盖。

系统级同步 Push 的 Firebase、APNs、客户端资源、服务端凭证和数据库迁移配置见
[`../../docs/SYNC_PUSH_DEPLOYMENT.md`](../../docs/SYNC_PUSH_DEPLOYMENT.md)。
