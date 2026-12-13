package io.github.lumberwizard.shopsync.testing

import io.github.lumberwizard.shopsync.data.HouseholdRepository
import io.github.lumberwizard.shopsync.data.Invite
import io.github.lumberwizard.shopsync.data.JoinRequest
import io.github.lumberwizard.shopsync.data.JoinResult
import io.github.lumberwizard.shopsync.data.ServerException
import io.github.lumberwizard.shopsync.data.Session
import io.github.lumberwizard.shopsync.domain.household.Household
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow

/** Records calls; each call throws [failure] if set. */
class FakeHouseholdRepository : HouseholdRepository {
    val sessionFlow = MutableStateFlow<Session>(Session.Loading)
    val calls = mutableListOf<String>()
    var failure: ServerException? = null
    var joinResult = JoinResult.JOINED
    var nextInvite = Invite("ABCDEFGHJKMN", 0)

    override fun session(): Flow<Session> = sessionFlow

    private fun record(call: String) {
        calls += call
        failure?.let { throw it }
    }

    override suspend fun create(displayName: String, householdName: String) {
        record("create($displayName, $householdName)")
    }

    override suspend fun join(displayName: String, request: JoinRequest): JoinResult {
        val key = request.key?.let { ", key v${it.version}" }.orEmpty()
        record("join($displayName, ${request.code}$key)")
        return joinResult
    }

    override suspend fun createInvite(householdId: String): Invite {
        record("createInvite($householdId)")
        return nextInvite
    }

    override suspend fun makeTypable(invite: Invite): Invite {
        record("makeTypable(${invite.code})")
        return invite.copy(typable = true)
    }

    override suspend fun regenerateRecoveryCode(household: Household) {
        record("regenerate(${household.id})")
    }

    override suspend fun removeMember(householdId: String, uid: String) {
        record("remove($householdId, $uid)")
    }

    override suspend fun leave(householdId: String) {
        record("leave($householdId)")
    }
}
