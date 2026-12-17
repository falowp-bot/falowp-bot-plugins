import {createContext} from 'react'
import {request} from '../api'

export const Verification = createContext<{verified: boolean, refresh: () => void} | null>(null)
export const IsOwner = createContext(false)

export type Access = {
    role: 'VIEWER' | 'CHAT' | 'ADMIN' | 'OWNER'
    method: 'password' | 'passkey' | 'oauth'
    name: string
    idle: number
    expiresAt: number
}

export const canUsePasskeys = window.isSecureContext && location.hostname !== '127.0.0.1' &&
    typeof PublicKeyCredential !== 'undefined' && typeof PublicKeyCredential.parseCreationOptionsFromJSON === 'function' &&
    typeof PublicKeyCredential.parseRequestOptionsFromJSON === 'function' && typeof PublicKeyCredential.prototype.toJSON === 'function'

export type Registration = {botName: string, challenge: string, handle: string, exclude: string[]}

async function finish(credential: Credential | null, signal?: AbortSignal) {
    if (!(credential instanceof PublicKeyCredential)) throw new DOMException('', 'NotAllowedError')
    await request('api/auth/finish', {credential: credential.toJSON()}, signal)
}

export async function registerPasskey({botName, challenge, handle, exclude}: Registration, name: string) {
    const publicKey = PublicKeyCredential.parseCreationOptionsFromJSON({
        challenge,
        rp: {id: location.hostname, name: botName || 'QQ Native'},
        user: {id: handle, name: name + ' · ' + handle.slice(0, 6), displayName: name},
        pubKeyCredParams: [{type: 'public-key', alg: -7}, {type: 'public-key', alg: -257}],
        authenticatorSelection: {residentKey: 'required', requireResidentKey: true, userVerification: 'required'},
        attestation: 'none',
        excludeCredentials: exclude.map(id => ({id, type: 'public-key'})),
        timeout: 120000,
    })
    await finish(await navigator.credentials.create({publicKey}))
}

export async function signInWithLiguang() {
    const {url} = await request<{url: string}>('api/auth/start', {method: 'oauth'})
    location.assign(authorizeUrl(url))
}

export async function signInWithPasskey(mode: 'manual' | 'preferred' | 'autofill', signal?: AbortSignal) {
    const autofill = mode === 'autofill'
    if (autofill && !await PublicKeyCredential.isConditionalMediationAvailable?.()) return false
    const {challenge} = await request<{challenge: string}>('api/auth/start', {method: 'passkey'}, signal)
    const publicKey = PublicKeyCredential.parseRequestOptionsFromJSON({
        challenge, rpId: location.hostname, userVerification: 'required', timeout: 120000,
        ...(mode === 'preferred' ? {hints: ['client-device']} : {}),
    })
    const credential = await navigator.credentials.get({publicKey, signal, mediation: autofill ? 'conditional' : 'optional'})
    await finish(credential, signal)
    return true
}

function authorizeUrl(url: string) {
    const target = new URL(url)
    if (target.origin !== 'https://devops.blr19c.com' || target.pathname !== '/oauth2/authorize') throw new Error()
    return target
}

export type AccountBinding = {bindingId: string, name: string, subject: string}

/**
 * 授权窗口不持有管理台的引用。只有本次发起绑定的页面会接收回调
 */
export async function authorizeAccount(signal: AbortSignal) {
    const popup = window.open('about:blank', '_blank', 'popup,width=540,height=720')
    if (!popup) throw new DOMException('', 'NotAllowedError')
    popup.opener = null
    let channel: BroadcastChannel | undefined
    let checkClosed: number | undefined
    try {
        const {url} = await request<{url: string}>('api/settings/oauth/start', {}, signal)
        const target = authorizeUrl(url)
        const state = target.searchParams.get('state')
        if (!state?.startsWith('bind.')) throw new Error()
        channel = new BroadcastChannel(state)
        const receiver = channel
        const waiting = AbortSignal.any([signal, AbortSignal.timeout(180000)])
        const code = await new Promise<string>((resolve, reject) => {
            waiting.throwIfAborted()
            waiting.addEventListener('abort', () => reject(waiting.reason), {once: true})
            receiver.onmessage = event => resolve(event.data)
            checkClosed = window.setInterval(() => {
                if (popup.closed) resolve('')
            }, 500)
            popup.location.replace(target)
        })
        if (!code) return
        return await request<AccountBinding>('api/settings/oauth/finish', {code, state}, signal)
    } finally {
        window.clearInterval(checkClosed)
        channel?.close()
        popup.close()
    }
}

/**
 * 回调参数只消费一次，立即从地址栏和浏览历史中移除
 */
export function oauthCallback() {
    const query = new URLSearchParams(location.search)
    if (!query.has('code') && !query.has('error')) return
    history.replaceState(null, '', location.pathname)
    return {code: query.get('error') ? '' : query.get('code'), state: query.get('state')}
}

export function keyError(error: unknown) {
    if (error instanceof DOMException && error.name === 'NotAllowedError') return '设备验证已取消或超时。'
    if (error instanceof DOMException && error.name === 'InvalidStateError') return '这台设备已绑定通行密钥。'
    return '通行密钥验证失败，请确认所用设备和管理台地址。'
}

/**
 * 只能用建立当前会话的密钥确认本次调用
 */
export async function verifyInvocation(invocation: object) {
    const {challenge, key} = await request<{challenge: string, key: string}>('api/invoke/challenge', invocation)
    return {invocation, assertion: await assertion(challenge, [key])}
}

export async function verifyOwner() {
    const {challenge, keys} = await request<{challenge: string, keys: string[]}>('api/verification/start', {})
    if (!keys.length) throw new DOMException('', 'NotAllowedError')
    await request('api/verification/finish', await assertion(challenge, keys))
}

async function assertion(challenge: string, keys: string[]) {
    const publicKey = PublicKeyCredential.parseRequestOptionsFromJSON({
        challenge, rpId: location.hostname, userVerification: 'required', timeout: 90000,
        allowCredentials: keys.map(id => ({type: 'public-key', id})),
    })
    const credential = await navigator.credentials.get({publicKey})
    if (!(credential instanceof PublicKeyCredential)) throw new DOMException('', 'NotAllowedError')
    return credential.toJSON()
}
