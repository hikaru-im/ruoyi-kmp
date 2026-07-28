# Sync Push Deployment

系统级 Push 只负责在 App 被挂起时提供 best-effort 同步唤醒。通知只包含
`type=sync-change`、`resource` 和可选 `cursor`；客户端收到后仍通过 Changes API
拉取并事务应用权威数据。Push 丢失、重复或乱序都不能改变 cursor 和业务状态。

## Prerequisites

1. 在 Firebase 项目中启用 Firebase Cloud Messaging API。
2. 为 Android 创建包名为 `im.hikaru.ruoyi.app` 的应用。
3. 为 iOS 创建与 Xcode `PRODUCT_BUNDLE_IDENTIFIER` 一致的应用。
4. 对已有数据库执行对应的 `2026-07-27-app-sync-push.sql` 增量迁移。

不要提交 service account JSON、APNs `.p8` 私钥或其他服务端凭证。

## Android

客户端使用 Firebase Messaging `25.1.1` 的 installation ID 注册 API。`AndroidManifest.xml`
已经启用 `firebase_messaging_installation_id_enabled`，应用启动后调用 `register()`，并在
`FirebaseMessagingService.onRegistered()` 中把 FID 注册到当前 tenant/member scope。

当前 Amper 工程没有应用 Google Services Gradle 插件。应用会直接读取 Firebase 控制台下载的
标准配置文件，因此将 Android 的 `google-services.json` 放到
`apps/android-app/resources/google-services.json` 即可。加载器按运行时 package name 选择
匹配的 client，使用 `mobilesdk_app_id`、API key、project number、project ID 和可选 storage
bucket 构造默认 `FirebaseApp`。该路径已加入 `.gitignore`，CI 和本地发布环境需要在构建前注入文件。

没有该资源或配置与 `im.hikaru.ruoyi.app` 不匹配时，应用会安全跳过 Push 初始化，
前台恢复、网络恢复、WebSocket 和周期同步仍然可用。

验证 Android 配置：

```bash
./kotlin build -m android-app
```

在真机登录后，服务端 `app_sync_push_device` 应出现平台为 `ANDROID` 的 registration
identifier。制造该用户可见的同步 change 后，后台 App 应收到 high-priority data message，
并排入唯一的 expedited WorkManager 同步任务。

## iOS

Xcode 工程已经通过 SPM 固定 FirebaseCore/FirebaseMessaging `12.16.0`，并声明：

- `aps-environment` entitlement；
- `UIBackgroundModes = remote-notification`；
- Firebase Messaging delegate 与 APNs token 转交；
- silent data notification 的后台回调。

从 Firebase 控制台下载 `GoogleService-Info.plist`，放到 `apps/ios-app/src/`，确认 Xcode
target 将其包含进 App bundle；该文件同样由构建环境注入且不会提交。随后在 Firebase Console 的 Cloud Messaging 设置中上传
Apple Developer 生成的 APNs Authentication Key，并核对 Team ID、Key ID 和 bundle ID。

`Debug` 使用 development APNs entitlement，`Release` 使用 production。模拟器不能替代真机
验证。必须在 macOS/Xcode 中确认 SPM 解析、签名、APNs 注册、后台 silent notification 和
Kotlin framework 桥接；Linux 上的 `./kotlin build -m ios-app` 显示 `Nothing to build` 不构成
iOS 构建证明。

## Server

服务端默认关闭 Firebase Push。推荐使用 workload identity 或 Application Default
Credentials；必须使用 JSON 时，将文件挂载在仓库之外，并用 `file:` URI 指定：

```text
YUDAO_SYNC_PUSH_FIREBASE_ENABLED=true
YUDAO_SYNC_PUSH_FIREBASE_PROJECT_ID=my-firebase-project
YUDAO_SYNC_PUSH_FIREBASE_CREDENTIALS=file:/run/secrets/firebase-service-account.json
```

使用 ADC 时留空 `YUDAO_SYNC_PUSH_FIREBASE_CREDENTIALS`，并按运行环境配置
`GOOGLE_APPLICATION_CREDENTIALS` 或 workload identity。身份需要调用 FCM HTTP v1
`messages:send` 的最小权限。

注册接口均位于 `/app-api` 认证边界内，并依赖当前 tenant header 和 Member session：

```text
POST /app-api/sync/push-devices/register
POST /app-api/sync/push-devices/unregister
```

同一 registration identifier 重复注册是幂等的，账号或租户变化会把它转移到新 scope；注销
只能删除当前 scope 的记录。FCM 返回 `UNREGISTERED` 时服务端会删除对应失效记录。

## Production Checklist

- Firebase Android/iOS App 与服务端 `project-id` 属于同一项目。
- Android FID 和 iOS Messaging token 都能在登录后写入正确的 tenant/member scope。
- 服务端凭证不进入镜像、仓库、日志或客户端包。
- APNs development/production 环境与 Xcode 构建配置一致。
- Push payload 不包含 access token、个人资料或业务快照。
- 禁用 Firebase 时同步仍能通过前台、网络、WebSocket 和周期触发最终收敛。
- 重复 Push 只合并为同步请求，不直接推进 cursor。
- 无效 registration identifier 会清理，其他 tenant/member 的记录不会被误删。
