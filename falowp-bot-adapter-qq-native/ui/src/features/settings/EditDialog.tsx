import {Fingerprint, KeyRound, Settings2, Trash2, UserRoundCheck} from 'lucide-react'
import {useState, type SubmitEvent} from 'react'
import {reason, request, RequestError} from '../../shared/api'
import {OwnerVerification} from '../../shared/auth/OwnerVerification'
import {keyError, registerPasskey, type Registration} from '../../shared/auth/auth'
import {ChoiceField, Toggle} from '../../shared/ui/Controls'
import {CopyButton} from '../../shared/ui/CopyButton'
import {Form, FormActions, FieldError} from '../../shared/ui/Form'
import {Dialog} from '../../shared/ui/PanelDialog'
import {PolicyFields, ChatScope, CapabilityScope} from './AccessFields'
import {roles, titles, callback, type SettingsData, type Entry, type Edit} from './settings'

const submitLabels: Record<Edit['action'], string> = {
    allow: '确认添加', register: '继续验证设备', remove: '确认撤销', reset: '确认重置',
    disconnect: '确认移除', policy: '保存', configure: '保存', role: '保存',
}

export function EditDialog({edit: {action, entry, binding}, data, close, saved, accountId}: {
    edit: Edit, data: SettingsData, accountId?: string, close: () => void, saved: () => void
}) {
    const [busy, setBusy] = useState(false)
    const [error, setError] = useState('')
    const [trusted, setTrusted] = useState(entry?.ownerVerification ?? false)
    const [role, setRole] = useState(entry?.role ?? 'VIEWER')
    const {app} = data
    const [chats, setChats] = useState(entry?.permissions.chats)
    const [capabilities, setCapabilities] = useState(entry?.permissions.capabilities)
    // 未限定范围时省略字段，显式的空能力列表仍表示禁止调用
    const permissions = role === 'CHAT' && chats ? {chats} : role === 'ADMIN' && capabilities ? {capabilities} : {}
    const unchanged = action === 'role' && entry?.role === role && trusted === entry.ownerVerification &&
        chats === entry.permissions.chats && capabilities === entry.permissions.capabilities
    const passkey = action === 'register' || entry?.kind === 'passkey'
    const [clientId, setClientId] = useState(app?.clientId ?? '')
    const sameApp = app?.clientId === clientId.trim() && app.origin === location.origin
    const changeBlocked = action === 'configure' && !!app && !sameApp && data.credentials.some(it => it.kind === 'oauth')
    const destructive = action === 'remove' || action === 'reset' || action === 'disconnect'
    const adding = action === 'allow' || action === 'register'
    const grantOwner = (adding || action === 'role') && role === 'OWNER' && entry?.role !== 'OWNER'

    async function submit(event: SubmitEvent<HTMLFormElement>) {
        event.preventDefault()
        if (busy || changeBlocked) return
        const form = event.currentTarget
        const values = new FormData(form)
        setBusy(true)
        setError('')
        try {
            const result = await request<Registration>('api/settings', {
                action, id: entry?.id, bindingId: binding?.bindingId, ownerVerification: trusted,
                ...Object.fromEntries(values), ...permissions, enabled: values.has('enabled'), passkeys: values.has('passkeys'),
            })
            if (action === 'register') await registerPasskey(result, String(values.get('name')).trim())
            saved()
        } catch (cause) {
            setError(cause instanceof RequestError && cause.status === 403 ? '验证失败，请检查管理密码后重试'
                : action === 'allow' && cause instanceof RequestError && cause.status === 400
                    ? '本次授权已失效，请关闭窗口后重新添加账号'
                : action === 'register' && !(cause instanceof RequestError) ? keyError(cause) : reason(cause))
        } finally {
            setBusy(false)
        }
    }

    return <Dialog title={titles[action]} busy={busy} close={close} tone={destructive ? 'orange' : passkey ? 'green' : 'blue'}
        icon={destructive ? Trash2 : action === 'policy' ? Settings2 : passkey ? Fingerprint : action === 'configure' ? KeyRound : UserRoundCheck}>
        <Form onSubmit={submit} className="dialog-form">
            {action === 'policy' && <PolicyFields policy={data.policy}/> }
            {action === 'configure' && <>
                <small>请在璃光开发者平台单独创建 OAuth 2.0 应用，勾选 profile 并填写下方的回调地址</small>
                <div className="spread callback"><code>{callback}</code><CopyButton text={callback}/></div>
                <label>Client ID
                    <input name="clientId" required maxLength={256} autoComplete="off"
                        value={clientId} onChange={event => setClientId(event.target.value)}/>
                    <FieldError name="clientId" message="请输入应用 ID"/>
                </label>
                <label>Client Secret
                    <input name="secret" type="password" autoComplete="new-password" required={!sameApp}
                        maxLength={2048} placeholder={sameApp ? '留空保留现有密钥' : '输入应用密钥'}/>
                    {!sameApp && <FieldError name="secret" message="请输入应用密钥"/>}
                </label>
                <Toggle name="enabled" initial={app?.enabled ?? true}>启用璃光登录</Toggle>
                {changeBlocked ? <p role="alert" className="error">更换应用或站点前，请先移除原有白名单账号</p>
                    : app && <small>保存后，所有通过璃光登录的会话都将退出</small>}
            </>}
            {entry && <p>「{entry.name}」{action === 'remove' ? '将无法再通过此方式登录' : '的权限将更新'}，相关登录会话会立即失效</p>}
            {action === 'disconnect' && <p>移除后将清除本地保存的应用 ID 和密钥，通行密钥仍可使用</p>}
            {action === 'reset' && <p>重置会删除已保存的应用、白名单和通行密钥，删除后无法恢复</p>}
            {action === 'register' && <label>密钥名称<input name="name" required maxLength={40}
                placeholder="例如，工作电脑" autoComplete="off"/><FieldError name="name" message="请为通行密钥命名"/></label>}
            {binding && <div className="row binding-profile">
                <UserRoundCheck/><div><strong>{binding.name}</strong><small>璃光 ID · {binding.subject}</small></div>
            </div>}
            {(adding || action === 'role') && <ChoiceField label="登录权限" name="role" value={role}
                options={(['VIEWER', 'CHAT', 'ADMIN', 'OWNER'] as const).map(value => ({value, label: roles[value][0]}))}
                change={value => setRole(value as Entry['role'])} hint={roles[role][1]}/>}
            {(adding || action === 'role') && role === 'CHAT' && <>
                <Toggle checked={!!chats} change={on => setChats(on ? [] : undefined)}>仅允许指定会话</Toggle>
                {chats && (accountId ? <ChatScope accountId={accountId} values={chats} change={setChats}/>
                    : <small>请先登录 QQ，再选择会话</small>)}
            </>}
            {(adding || action === 'role') && role === 'ADMIN' && <>
                <Toggle checked={!!capabilities} change={on => setCapabilities(on ? [] : undefined)}>仅允许指定能力</Toggle>
                {capabilities && <>
                    <small>{passkey ? '执行写操作时需用这把通行密钥确认身份' : '只能向璃光账号授予只读能力'}</small>
                    <CapabilityScope values={capabilities} change={setCapabilities} passkey={passkey}/>
                </>}
            </>}
            {passkey && (action === 'register' || action === 'role') && <>
                <Toggle checked={trusted} change={setTrusted} hint="请仅在自己的设备上开启，此设置不影响登录权限">
                    允许用于所有者二次验证
                </Toggle>
            </>}
            <OwnerVerification requirePassword={grantOwner || trusted && !entry?.ownerVerification}/>
            {error && <p className="error" role="alert">{error}</p>}
            <FormActions cancel={close} busy={busy} danger={destructive} submit={submitLabels[action]}
                disabled={changeBlocked || unchanged || role === 'CHAT' && chats?.length === 0}/>
        </Form>
    </Dialog>
}
