package io.github.lumberwizard.shopsync.testing

import io.github.lumberwizard.shopsync.data.HouseholdRepository
import io.github.lumberwizard.shopsync.data.Invite
import io.github.lumberwizard.shopsync.data.JoinResult
import io.github.lumberwizard.shopsync.data.ServerException
import io.github.lumberwizard.shopsync.data.Session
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

    override suspend fun join(displayName: String, code: String): JoinResult {
        record("join($displayName, $code)")
        return joinResult
    }

    override suspend fun createInvite(householdId: String): Invite {
        record("createInvite($householdId)")
        return nextInvite
    }

    override suspend fun regenerateRecoveryCode(householdId: String, oldCode: String) {
        record("regenerate($householdId, $oldCode)")
    }

    override suspend fun removeMember(householdId: String, uid: String, recoveryCode: String) {
        record("remove($householdId, $uid, $recoveryCode)")
    }

    override suspend fun leave(householdId: String) {
        record("leave($householdId)")
    }
}
