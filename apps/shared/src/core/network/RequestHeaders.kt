package im.hikaru.ruoyi.client.core.network

import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.header

const val TENANT_ID_HEADER = "tenant-id"

fun HttpRequestBuilder.withTenant(tenantId: Long) {
    header(TENANT_ID_HEADER, tenantId.toString())
}
