package com.ftw.ring.camera

import android.content.Context
import android.util.Base64
import com.ftw.connectivity.android.AwareController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Bridges a verified invitation to the real authenticated, encrypted Aware transport. */
class AwareSessionCoordinator(
    context: Context,
    private val invitation: JoinInvitation,
    private val role: AwareController.Role,
    private val onState: (AwareController.State, String?) -> Unit,
) : AutoCloseable {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val secret = invitation.transportSecretBytes()
    private val controller = AwareController(
        context = context.applicationContext,
        credentialSource = object : AwareController.CredentialSource {
            override suspend fun loadAllowlistedCredentials(): List<AwareController.Credential> = listOf(
                AwareController.Credential(invitation.parentDeviceId, secret.copyOf())
            )
        },
        security = object : AwareController.SecurityPolicy {
            override suspend fun authorizePeer(peerId: String, peerRole: AwareController.Role): Boolean =
                invitation.verify() && peerId == invitation.parentDeviceId && peerRole == role
            override suspend fun validateEncryptedSignature(peerId: String, encryptedEnvelope: ByteArray): Boolean = false
            override suspend fun authorizeReceive(peerId: String, encryptedEnvelope: ByteArray): Boolean = false
            override suspend fun authorizeSend(peerId: String, encryptedEnvelope: ByteArray): Boolean = false
        },
        receiver = object : AwareController.EncryptedEventReceiver {
            override suspend fun receiveEncryptedEvent(peerId: String, encryptedEnvelope: ByteArray) { /* no opaque event API until host authorization exists */ }
        },
        observer = object : AwareController.Observer {
            override fun onState(state: AwareController.State, peerId: String?) { onState(state, peerId) }
        },
    )

    fun readiness(): AwareController.Readiness = controller.readiness()
    fun start() {
        if (!invitation.verify() || secret.size != 32) { onState(AwareController.State.BLOCKED, null); return }
        scope.launch {
            controller.update(AwareController.Settings(
                optedIn = true,
                discoveryAllowed = true,
                role = role,
                initiatorPeerId = if (role == AwareController.Role.SUBSCRIBER) invitation.parentDeviceId else null,
            ))
        }
    }
    fun stop() { scope.launch { runCatching { controller.stop() } } }
    override fun close() { scope.launch { runCatching { controller.shutdown() } }; scope.cancel(); secret.fill(0) }
}

private fun JoinInvitation.transportSecretBytes(): ByteArray = runCatching {
    Base64.decode(transportSecret, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
}.getOrDefault(ByteArray(0))
