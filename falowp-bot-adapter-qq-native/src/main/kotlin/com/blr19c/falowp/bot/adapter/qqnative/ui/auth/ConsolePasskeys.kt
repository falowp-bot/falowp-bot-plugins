package com.blr19c.falowp.bot.adapter.qqnative.ui.auth

import com.webauthn4j.WebAuthnManager
import com.webauthn4j.converter.AttestedCredentialDataConverter
import com.webauthn4j.converter.util.ObjectConverter
import com.webauthn4j.credential.CredentialRecordImpl
import com.webauthn4j.data.AuthenticationParameters
import com.webauthn4j.data.PublicKeyCredentialParameters
import com.webauthn4j.data.PublicKeyCredentialType
import com.webauthn4j.data.RegistrationParameters
import com.webauthn4j.data.attestation.statement.COSEAlgorithmIdentifier
import com.webauthn4j.data.client.Origin
import com.webauthn4j.data.client.challenge.DefaultChallenge
import com.webauthn4j.server.ServerProperty
import tools.jackson.databind.JsonNode
import java.net.URI
import java.util.Base64

internal data class PasskeyData(
    val publicData: String, val handle: String, val counter: Long, val eligible: Boolean, val backedUp: Boolean
)

/**
 * 只使用可发现凭据，注册和登录均要求用户在设备上完成验证
 * 不请求厂商证明，不收集生物特征
 */
internal object ConsolePasskeys {
    private val converter = ObjectConverter()
    private val keys = AttestedCredentialDataConverter(converter)
    private val manager = WebAuthnManager.createNonStrictWebAuthnManager(converter)
    private val algorithms = listOf(COSEAlgorithmIdentifier.ES256, COSEAlgorithmIdentifier.RS256)
        .map { PublicKeyCredentialParameters(PublicKeyCredentialType.PUBLIC_KEY, it) }

    private fun server(origin: String, challenge: String) = ServerProperty.builder()
        .origin(Origin(origin))
        .rpId(URI(origin).host)
        .challenge(DefaultChallenge(Base64.getUrlDecoder().decode(challenge)))
        .build()

    fun register(origin: String, challenge: String, response: JsonNode, handle: String): PasskeyData {
        val options = RegistrationParameters(server(origin, challenge), algorithms, true, true)
        val data = manager.verifyRegistrationResponseJSON(response.toString(), options)
        require(data.collectedClientData?.crossOrigin == false)
        val auth = requireNotNull(data.attestationObject).authenticatorData
        val key = requireNotNull(auth.attestedCredentialData)
        require(key.credentialId.base64Url() == response.path("rawId").asString(""))
        return PasskeyData(keys.convert(key).base64Url(), handle, auth.signCount, auth.isFlagBE, auth.isFlagBS)
    }

    fun verify(origin: String, challenge: String, response: JsonNode, saved: PasskeyData, bound: Boolean = false): PasskeyData {
        val key = keys.convert(Base64.getUrlDecoder().decode(saved.publicData))
        val record = CredentialRecordImpl(
            null, true, saved.eligible, saved.backedUp, saved.counter, key, null, null, null, null
        )
        val options = AuthenticationParameters(server(origin, challenge), record, listOf(key.credentialId), true, true)
        val data = manager.verifyAuthenticationResponseJSON(response.toString(), options)
        require(data.collectedClientData?.crossOrigin == false)
        require(data.userHandle?.base64Url() == saved.handle || bound && data.userHandle == null)
        val auth = requireNotNull(data.authenticatorData)
        require(auth.isFlagBE == saved.eligible)
        require(auth.signCount > saved.counter || auth.signCount == 0L && saved.counter == 0L)
        return saved.copy(counter = auth.signCount, backedUp = auth.isFlagBS)
    }
}
