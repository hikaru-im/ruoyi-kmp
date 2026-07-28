package im.hikaru.ruoyi.client.feature.member.presentation

import im.hikaru.ruoyi.client.feature.member.domain.AddressConflictResolutionOutcome
import im.hikaru.ruoyi.client.feature.member.domain.AddressRefreshOutcome
import im.hikaru.ruoyi.client.feature.member.domain.AddressRejectedResolutionOutcome
import im.hikaru.ruoyi.client.feature.member.domain.AddressWriteOutcome
import im.hikaru.ruoyi.client.feature.member.domain.MemberAddress
import im.hikaru.ruoyi.client.feature.member.domain.MemberAddressConflict
import im.hikaru.ruoyi.client.feature.member.domain.MemberAddressConflictResolution
import im.hikaru.ruoyi.client.feature.member.domain.MemberAddressRejectedUpdate
import im.hikaru.ruoyi.client.feature.member.domain.MemberAddressRepository
import im.hikaru.ruoyi.client.feature.member.domain.NewMemberAddress
import im.hikaru.ruoyi.client.feature.system.domain.AppAreaNode
import im.hikaru.ruoyi.client.feature.system.domain.AppAreaRepository
import im.hikaru.ruoyi.client.feature.system.domain.AppDataRefreshOutcome
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull

@OptIn(ExperimentalCoroutinesApi::class)
class MemberAddressViewModelTest {
    private val dispatcher = StandardTestDispatcher()

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun validCreateQueuesANewAddressAndClosesTheEditor() = runTest {
        val repository = FakeMemberAddressRepository()
        val viewModel = viewModel(repository)
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.uiState.collect() }
        advanceUntilIdle()

        viewModel.onAction(MemberAddressUiAction.Add)
        viewModel.onAction(MemberAddressUiAction.EditNameChanged("New member"))
        viewModel.onAction(MemberAddressUiAction.EditMobileChanged("13900000000"))
        viewModel.onAction(MemberAddressUiAction.OpenAreaPicker)
        viewModel.onAction(MemberAddressUiAction.SelectArea(100))
        viewModel.onAction(MemberAddressUiAction.EditDetailChanged("New street"))
        viewModel.onAction(MemberAddressUiAction.SaveEdit)
        advanceUntilIdle()

        assertEquals("New member", repository.queuedNewAddress?.name)
        assertEquals(100, repository.queuedNewAddress?.areaId)
        assertNull(viewModel.uiState.value.edit)
        assertIs<AddressOperationState.Succeeded>(viewModel.uiState.value.operation)
    }

    @Test
    fun confirmedDeleteQueuesTheSelectedAddress() = runTest {
        val repository = FakeMemberAddressRepository()
        val viewModel = viewModel(repository)
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.uiState.collect() }
        advanceUntilIdle()

        viewModel.onAction(MemberAddressUiAction.RequestDelete(42))
        viewModel.onAction(MemberAddressUiAction.ConfirmDelete)
        advanceUntilIdle()

        assertEquals(42, repository.deletedAddressId)
        assertNull(viewModel.uiState.value.deleteCandidate)
        assertIs<AddressOperationState.Succeeded>(viewModel.uiState.value.operation)
    }

    @Test
    fun validEditQueuesTheAddressAndClosesTheEditor() = runTest {
        val repository = FakeMemberAddressRepository()
        val viewModel = viewModel(repository)
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.uiState.collect() }
        advanceUntilIdle()

        viewModel.onAction(MemberAddressUiAction.Edit(42))
        viewModel.onAction(MemberAddressUiAction.EditNameChanged("  Updated  "))
        viewModel.onAction(MemberAddressUiAction.SaveEdit)
        advanceUntilIdle()

        assertEquals("Updated", repository.queuedAddress?.name)
        assertNull(viewModel.uiState.value.edit)
        assertIs<AddressOperationState.Succeeded>(viewModel.uiState.value.operation)
    }

    @Test
    fun incompleteEditStaysOpenAndDoesNotQueueACommand() = runTest {
        val repository = FakeMemberAddressRepository()
        val viewModel = viewModel(repository)
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.uiState.collect() }
        advanceUntilIdle()

        viewModel.onAction(MemberAddressUiAction.Edit(42))
        viewModel.onAction(MemberAddressUiAction.EditMobileChanged(" "))
        viewModel.onAction(MemberAddressUiAction.SaveEdit)
        advanceUntilIdle()

        assertNull(repository.queuedAddress)
        assertNotNull(viewModel.uiState.value.edit?.errorMessage)
    }

    @Test
    fun conflictChoiceIsForwardedAndPublishesSuccessState() = runTest {
        val repository = FakeMemberAddressRepository()
        val viewModel = viewModel(repository)
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.uiState.collect() }
        advanceUntilIdle()

        viewModel.onAction(
            MemberAddressUiAction.ResolveConflict(
                commandId = "conflict-1",
                resolution = MemberAddressConflictResolution.KeepLocal,
            ),
        )
        advanceUntilIdle()

        assertEquals("conflict-1", repository.resolvedCommandId)
        assertEquals(MemberAddressConflictResolution.KeepLocal, repository.resolution)
        assertIs<AddressOperationState.Succeeded>(viewModel.uiState.value.operation)
    }

    @Test
    fun rejectedUpdateCanBeReopenedFromItsPersistedLocalPayload() = runTest {
        val repository = FakeMemberAddressRepository(
            initialRejected = listOf(rejectedUpdate()),
        )
        val viewModel = viewModel(repository)
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.uiState.collect() }
        advanceUntilIdle()

        viewModel.onAction(MemberAddressUiAction.EditRejected("rejected-1"))
        viewModel.onAction(MemberAddressUiAction.EditNameChanged("Corrected"))
        viewModel.onAction(MemberAddressUiAction.SaveEdit)
        advanceUntilIdle()

        assertEquals("Corrected", repository.queuedAddress?.name)
        assertNull(viewModel.uiState.value.edit)
    }

    @Test
    fun rejectedUpdateCanBeDiscarded() = runTest {
        val repository = FakeMemberAddressRepository(
            initialRejected = listOf(rejectedUpdate()),
        )
        val viewModel = viewModel(repository)
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.uiState.collect() }
        advanceUntilIdle()

        viewModel.onAction(MemberAddressUiAction.DiscardRejected("rejected-1"))
        advanceUntilIdle()

        assertEquals("rejected-1", repository.discardedCommandId)
        assertIs<AddressOperationState.Succeeded>(viewModel.uiState.value.operation)
    }

    private fun viewModel(repository: MemberAddressRepository): MemberAddressViewModel =
        MemberAddressViewModel(repository, FakeAreaRepository())
}

private class FakeMemberAddressRepository(
    initialRejected: List<MemberAddressRejectedUpdate> = emptyList(),
) : MemberAddressRepository {
    var queuedNewAddress: NewMemberAddress? = null
        private set
    var deletedAddressId: Long? = null
        private set

    override suspend fun queueCreate(
        address: NewMemberAddress,
    ): AddressWriteOutcome {
        queuedNewAddress = address
        return AddressWriteOutcome.Queued
    }

    override suspend fun queueDelete(addressId: Long): AddressWriteOutcome {
        deletedAddressId = addressId
        return AddressWriteOutcome.Queued
    }

    private val addresses = MutableStateFlow(
        listOf(
            MemberAddress(
                id = 42,
                name = "Original",
                mobile = "13800000000",
                areaId = 100,
                areaName = "Area",
                detailAddress = "Street 1",
                defaultStatus = false,
                version = 1,
            ),
        ),
    )
    private val conflicts = MutableStateFlow<List<MemberAddressConflict>>(emptyList())
    private val rejected = MutableStateFlow(initialRejected)
    var queuedAddress: MemberAddress? = null
        private set
    var resolvedCommandId: String? = null
        private set
    var resolution: MemberAddressConflictResolution? = null
        private set
    var discardedCommandId: String? = null
        private set
    var writeOutcome: AddressWriteOutcome = AddressWriteOutcome.Queued
    var conflictOutcome: AddressConflictResolutionOutcome = AddressConflictResolutionOutcome.Resolved
    var rejectedOutcome: AddressRejectedResolutionOutcome = AddressRejectedResolutionOutcome.Resolved

    override fun observeAddresses(): Flow<List<MemberAddress>> = addresses

    override fun observeConflicts(): Flow<List<MemberAddressConflict>> = conflicts

    override fun observeRejectedUpdates(): Flow<List<MemberAddressRejectedUpdate>> = rejected

    override suspend fun refreshIfStale(force: Boolean): AddressRefreshOutcome = AddressRefreshOutcome.Skipped

    override suspend fun queueUpdate(address: MemberAddress): AddressWriteOutcome {
        queuedAddress = address
        return writeOutcome
    }

    override suspend fun resolveConflict(
        commandId: String,
        resolution: MemberAddressConflictResolution,
    ): AddressConflictResolutionOutcome {
        resolvedCommandId = commandId
        this.resolution = resolution
        return conflictOutcome
    }

    override suspend fun discardRejectedUpdate(commandId: String): AddressRejectedResolutionOutcome {
        discardedCommandId = commandId
        return rejectedOutcome
    }
}

private class FakeAreaRepository : AppAreaRepository {
    override fun observeTree(): Flow<List<AppAreaNode>> = MutableStateFlow(
        listOf(AppAreaNode(id = 100, name = "Area")),
    )

    override suspend fun refreshIfStale(force: Boolean): AppDataRefreshOutcome = AppDataRefreshOutcome.Skipped
}

private fun rejectedUpdate() = MemberAddressRejectedUpdate(
    commandId = "rejected-1",
    addressId = 42,
    localAddress = MemberAddress(
        id = 42,
        name = "Rejected",
        mobile = "13800000000",
        areaId = 100,
        areaName = null,
        detailAddress = "Rejected street",
        defaultStatus = false,
        version = 1,
    ),
    reasonCode = "COMMAND_REJECTED",
)
