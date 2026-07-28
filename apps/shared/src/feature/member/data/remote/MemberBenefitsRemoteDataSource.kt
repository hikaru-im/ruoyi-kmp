package im.hikaru.ruoyi.client.feature.member.data.remote

import im.hikaru.ruoyi.client.core.network.ApiConfig
import im.hikaru.ruoyi.client.core.network.requireApiData
import im.hikaru.ruoyi.contracts.app.member.MemberExperienceRecordPage
import im.hikaru.ruoyi.contracts.app.member.MemberPointRecordPage
import im.hikaru.ruoyi.contracts.app.member.MemberPointRecordQuery
import im.hikaru.ruoyi.contracts.app.member.MemberSignInConfigResponse
import im.hikaru.ruoyi.contracts.app.member.MemberSignInRecordPage
import im.hikaru.ruoyi.contracts.app.member.MemberSignInSummaryResponse
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.parameter

interface MemberSignInRemoteGateway {
    suspend fun signInConfigs(): List<MemberSignInConfigResponse>

    suspend fun signInSummary(): MemberSignInSummaryResponse

    suspend fun signInRecordPage(pageNo: Int, pageSize: Int): MemberSignInRecordPage
}

class MemberBenefitsRemoteDataSource(
    private val client: HttpClient,
    private val apiConfig: ApiConfig,
) : MemberSignInRemoteGateway {
    suspend fun experiencePage(pageNo: Int, pageSize: Int): MemberExperienceRecordPage = client
        .get(url("/app-api/member/experience-record/page")) {
            parameter("pageNo", pageNo)
            parameter("pageSize", pageSize)
        }
        .requireApiData()

    suspend fun pointPage(query: MemberPointRecordQuery): MemberPointRecordPage = client
        .get(url("/app-api/member/point/record/page")) {
            parameter("pageNo", query.pageNo)
            parameter("pageSize", query.pageSize)
            query.addStatus?.let { parameter("addStatus", it) }
        }
        .requireApiData()

    override suspend fun signInConfigs(): List<MemberSignInConfigResponse> = client
        .get(url("/app-api/member/sign-in/config/list"))
        .requireApiData()

    override suspend fun signInSummary(): MemberSignInSummaryResponse = client
        .get(url("/app-api/member/sign-in/record/get-summary"))
        .requireApiData()

    override suspend fun signInRecordPage(pageNo: Int, pageSize: Int): MemberSignInRecordPage = client
        .get(url("/app-api/member/sign-in/record/page")) {
            parameter("pageNo", pageNo)
            parameter("pageSize", pageSize)
        }
        .requireApiData()

    private fun url(path: String): String = "${apiConfig.baseUrl.trimEnd('/')}$path"
}
