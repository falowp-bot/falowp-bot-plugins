import {Button, Spinner} from '@heroui/react'
import {ExternalLink, Fingerprint, KeyRound, Plus, Settings2, Trash2, UserRoundCheck, UsersRound} from 'lucide-react'
import {useEffect, useState} from 'react'
import {useSystemTime} from '../../shared/time'
import {useResource} from '../../shared/api'
import {authorizeAccount, canUsePasskeys} from '../../shared/auth/auth'
import {CopyButton} from '../../shared/ui/CopyButton'
import {IconButton} from '../../shared/ui/IconButton'
import {Loading} from '../../shared/ui/Page'
import {EditDialog} from './EditDialog'
import {roles, callback, type SettingsData, type Entry, type Edit} from './settings'

function Entries({entries, edit}: {entries: Entry[], edit: (value: Edit) => void}) {
    const {date} = useSystemTime()
    return entries.map(entry => <div className="row security-entry" key={entry.id}>
        {entry.kind === 'oauth' ? <UserRoundCheck/> : <KeyRound/>}
        <div><strong>{entry.name}</strong>{entry.ownerVerification && <span className="pill good">可复核</span>}
            <small>{entry.subject ?? entry.origin} · {date(entry.createdAt)}</small>
        </div>
        <Button variant="outline" size="sm" aria-label={'更改权限 ' + entry.name} onPress={() => edit({action: 'role', entry})}>
            {roles[entry.role][0]}<Settings2/>
        </Button>
        <IconButton className="icon remove" size="sm" aria-label={'撤销 ' + entry.name}
                onPress={() => edit({action: 'remove', entry})}><Trash2/></IconButton>
    </div>)
}

export function LoginMethods({accountId}: {accountId?: string}) {
    const {data, error, refresh} = useResource<SettingsData>('api/settings')
    const [edit, setEdit] = useState<Edit>()
    const [authorizing, setAuthorizing] = useState<AbortController>()
    const [notice, setNotice] = useState('')
    useEffect(() => () => authorizing?.abort(), [authorizing])
    const close = () => setEdit(undefined)
    if (!data) return <Loading error={error}/>
    const dialog = edit && <EditDialog accountId={accountId} edit={edit} data={data} close={close} saved={() => { setNotice(''); close(); refresh() }}/>
    if (data.locked) return <section className="panel security-card">
        <h2>登录配置已锁定</h2>
        <p>当前管理密码无法解密旧配置。恢复原密码可以继续使用已有绑定，也可以重置后重新添加。</p>
        <Button variant="outline" onPress={() => setEdit({action: 'reset'})}>重置登录配置</Button>
        {dialog}
    </section>
    const {app, credentials} = data
    const allowed = credentials.filter(it => it.kind === 'oauth')
    const keys = credentials.filter(it => it.kind === 'passkey')
    const ready = app?.enabled && allowed.length > 0
    const here = app?.origin === location.origin
    const full = credentials.length >= 64
    async function addAccount() {
        if (authorizing) {
            authorizing.abort()
            return
        }
        const controller = new AbortController()
        setAuthorizing(controller)
        setNotice('')
        try {
            const binding = await authorizeAccount(controller.signal)
            if (!binding || controller.signal.aborted) return
            const existing = allowed.find(item => item.subject === binding.subject)
            if (existing) {
                setNotice('「' + existing.name + '」已在白名单中。')
                return
            }
            setEdit({action: 'allow', binding})
        } catch (cause) {
            if (controller.signal.aborted) return
            setNotice(cause instanceof DOMException && cause.name === 'NotAllowedError'
                ? '请允许此站点打开弹窗，然后重试。' : '璃光授权未完成，请检查应用配置并重新添加。')
        } finally {
            setAuthorizing(undefined)
        }
    }

    return <>
        <div className="spread login-policy">
            <div className="row"><Settings2/><small>登录有效期 {data.policy.minutes} 分钟{data.policy.idle > 0 && ' · 空闲 ' + data.policy.idle + ' 分钟后退出'}
                {!data.policy.passkeys && ' · 通行密钥登录已停用'}</small></div>
            <Button size="sm" variant="outline" onPress={() => setEdit({action: 'policy'})}>登录策略</Button>
        </div>
        <div className="login-settings">
        <section className="panel security-card">
            <div className="spread"><h2><Fingerprint/>通行密钥</h2>
                <Button variant="outline" size="sm" isDisabled={!canUsePasskeys || full || !!authorizing} onPress={() => setEdit({action: 'register'})}>
                    <Plus/>添加密钥
                </Button>
            </div>
            <p>可添加多把通行密钥，分别设置权限。使用指纹、面容或屏幕锁验证身份。</p>
            {full && <small>通行密钥和璃光账号已达 64 个的总上限，请先移除不再使用的绑定。</small>}
            {!canUsePasskeys && <small className="error">{location.hostname === '127.0.0.1'
                ? <>请通过 <a href={callback.replace('127.0.0.1', 'localhost')}>localhost</a> 登录并绑定密钥。</>
                : '当前浏览器不支持通行密钥，请使用新版浏览器和 HTTPS。'}</small>}
            <Entries entries={keys} edit={setEdit}/>
        </section>
        <section className="panel security-card oauth-app">
            <div className="spread"><h2><KeyRound/>璃光登录</h2>
                <span className={ready ? 'pill good' : 'pill'}>{!app ? '未配置' : !app.enabled ? '已停用' : ready ? '已启用' : '待添加账号'}</span>
            </div>
            <p>仅允许白名单中的璃光账号登录。应用只申请基本资料权限。</p>
            {app && <div><small>Client ID</small><code>{app.clientId}</code></div>}
            <div><small>回调地址</small>
                <div className="spread callback"><code>{(app?.origin ?? location.origin) + '/qq-native/'}</code>
                    <CopyButton text={(app?.origin ?? location.origin) + '/qq-native/'}/>
                </div>
            </div>
            {app && !here && <small className="error">请在上方回调地址管理此应用。</small>}
            <div className="spread app-actions">
                <a href="https://devops.blr19c.com/developer/oauth-apps" target="_blank" rel="noopener noreferrer">璃光开发者平台<ExternalLink/></a>
                <div className="row">
                    {app && !allowed.length && <IconButton className="icon remove" size="sm" aria-label="移除璃光应用"
                        onPress={() => setEdit({action: 'disconnect'})}><Trash2/></IconButton>}
                    <Button variant="outline" size="sm" onPress={() => setEdit({action: 'configure'})}><Settings2/>配置应用</Button>
                </div>
            </div>
        </section>
        <section className="panel security-card">
            <div className="spread"><h2><UsersRound/>账号白名单</h2>
                <Button variant="outline" size="sm" isDisabled={!here || full} onPress={addAccount}>
                    {authorizing ? <><Spinner size="sm"/>取消授权</> : <><Plus/>添加账号</>}
                </Button>
            </div>
            <p>{!app ? '配置璃光应用后，即可通过授权添加账号。'
                : authorizing ? '请在新窗口中选择要添加的璃光账号并授权。'
                : '通过璃光授权添加账号，新账号默认只能查看系统信息。'}</p>
            {notice && <small role="status">{notice}</small>}
            <Entries entries={allowed} edit={setEdit}/>
        </section>
        </div>
        {dialog}
    </>
}
