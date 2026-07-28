# App API Scope

## Boundary

本项目的 App 是面向最终用户的 Kotlin Multiplatform 客户端，不承载后台管理业务。

客户端只允许依赖 `/app-api/**` 白名单，并使用 Member 身份；以下内容不进入 App：

- Admin 用户、租户、部门、岗位、角色、菜单和权限管理。
- Admin 登录、Admin 菜单树和 Admin 权限模型。
- 后台配置、日志、代码生成、任务、数据库和运维接口。

后端 Controller 包名决定 API 前缀：

```text
**.controller.app.**   -> /app-api
**.controller.admin.** -> /admin-api
```

App 的会话模型必须是 `AppSession`/Member 身份，不能把 `AuthPermissionInfo`、`AuthMenu`、`roles` 或 `permissions` 作为客户端导航和安全依据。服务端仍然负责最终认证、租户隔离和权限校验。

## Current inventory

当前后端共有 50 条 `/app-api/**` 操作，完整清单见 [APP_API_CATALOG.md](APP_API_CATALOG.md)：

| 模块 | 数量 | 客户端边界 |
| --- | ---: | --- |
| System | 3 | 仅使用 App 启动所需的公开基础数据 |
| Infra | 3 | 只在真实文件/附件业务需要时接入 |
| Member | 34 | App 的身份、自助服务和会员业务主域 |
| Pay | 10 | 发生支付/钱包业务时按需接入 |

## Client data rules

1. `apps/shared` 只为白名单接口建立 contract、RemoteDataSource 和 Repository。
2. 网络响应先写入 Room，再由 Room `Flow` 驱动 UI；网络响应不能直接作为页面数据源。
3. App 不把后台分页、导出、批量删除、分配和权限管理接口搬到客户端。
4. 离线可写业务必须在同一个 Room 事务中写入业务数据和 outbox command；当前同步白名单覆盖地址、
   个人资料和签到，其他业务不得把 CRUD 请求直接保存为通用重放任务。
5. Token 使用 Member 身份和平台安全存储；不写入普通业务表，也不使用 Admin 菜单/权限模型。

## Backend follow-ups

以下问题在对应 API 接入前必须处理：

- `AppSocialUserController.socialBind()` 已收敛为 Member 登录接口，避免公开注解与实际业务约束不一致。
- `MemberUserServiceImpl` 的可空 `SmsCodeApi` 不能在 Bean 缺失时跳过改手机号、改密码或重置密码的验证码校验。
- 文件上传/创建、短信、微信签名和二维码接口需要明确限流、参数校验、资源归属和租户边界。
- App logout/refresh 必须明确校验 Token 的 `UserTypeEnum.MEMBER`。
- 密码重置后应按产品策略撤销已有 Member Token。

## Excluded APIs

任何 `/admin-api/**` 接口都不属于客户端依赖，尤其包括：

```text
/admin-api/system/user/**
/admin-api/system/dept/**
/admin-api/system/role/**
/admin-api/system/menu/**
/admin-api/system/permission/**
/admin-api/system/tenant/**
/admin-api/infra/config/**
/admin-api/infra/codegen/**
/admin-api/infra/job/**
/admin-api/infra/logger/**
```

即使 Admin 和 App 返回字段相似，也必须通过 `controller.app` 的 App DTO 暴露，不能让客户端绕过 App Controller 复用 Admin API。
