import {Button} from '@heroui/react'
import {Laptop, Pencil, Fingerprint} from 'lucide-react'
import {useState, type SubmitEvent} from 'react'
import {reason, request, RequestError, useResource} from '../../shared/api'
import {OwnerVerification} from '../../shared/auth/OwnerVerification'
import {Toggle} from '../../shared/ui/Controls'
import {FieldError, Form, FormActions} from '../../shared/ui/Form'
import {Loading} from '../../shared/ui/Page'
import {Dialog} from '../../shared/ui/PanelDialog'

type Device = {
    ready: true, revision: string, version: string, arch: string,
    hostname: string, hostNameAtStart: string, nextHostname: string,
    release: string, hostRelease: string, nextRelease: string,
    fingerprint: string, nativeFingerprint: string, guidMatches: boolean
}

const path = 'api/settings/qq-device'

export function QQDevice() {
    const {data, error, refresh} = useResource<Device | {ready: false}>(path, 10000)
    const [editing, setEditing] = useState<Device>()
    if (!data) return <Loading error={error}/>
    if (!data.ready) return <section className="panel security-card">
        <h2><Laptop/>QQ 设备</h2><p>正在等待 QQ 核心提供设备信息。</p>
    </section>
    const pending = data.hostname !== data.nextHostname || data.release !== data.nextRelease
    return <>
        <section className="panel security-card qq-device">
            <div className="spread">
                <h2><Laptop/>QQ 登录设备</h2>
                <Button variant="outline" size="sm" onPress={() => setEditing(data)}><Pencil/>编辑设备</Button>
            </div>
            <div className="qq-device-grid">
                <div><small>设备名称</small><strong>{data.hostname}</strong></div>
                <div><small>客户端</small><strong>Linux QQ {data.version} · {data.arch}</strong></div>
                <div><small>内核版本</small><strong>{data.release}</strong></div>
            </div>
            {pending && <div className="qq-device-pending" role="status">
                <strong>下次 QQ 核心启动时生效</strong>
                {data.hostname !== data.nextHostname && <p>设备名称　{data.hostname} → {data.nextHostname}</p>}
                {data.release !== data.nextRelease && <p>内核版本　{data.release} → {data.nextRelease}</p>}
            </div>}
        </section>
        <section className="panel security-card qq-device">
            <div className="spread">
                <h2><Fingerprint/>设备标识</h2>
                <span className={'pill ' + (data.guidMatches ? 'good' : 'warning')}>
                    {data.guidMatches ? '标识一致' : '标识有变化'}
                </span>
            </div>
            <div className="qq-device-grid">
                <div><small>保存的 GUID 摘要</small><code>{data.fingerprint}</code></div>
                <div><small>NTQQ 原生 GUID 摘要</small><code>{data.nativeFingerprint}</code></div>
                <div><small>宿主机</small><strong>{data.hostNameAtStart}</strong><small>{data.hostRelease}</small></div>
            </div>
            {!data.guidMatches && <p className="error">原生设备标识与保存的记录不同。请检查 QQ 数据目录是否持久化，以及是否更换过宿主机。</p>}
        </section>
        {editing && <DeviceDialog device={editing} close={() => setEditing(undefined)} saved={() => {
            setEditing(undefined)
            refresh()
        }}/>}
    </>
}

function DeviceDialog({device, close, saved}: {device: Device, close: () => void, saved: () => void}) {
    const [name, setName] = useState(device.nextHostname)
    const [release, setRelease] = useState(device.nextRelease)
    const [busy, setBusy] = useState(false)
    const [error, setError] = useState('')
    const hostname = name.trim()
    const valid = /^[\p{L}\p{N}][\p{L}\p{N} ._-]*$/u.test(hostname)
    const unchanged = hostname === device.nextHostname && release === device.nextRelease

    async function submit(event: SubmitEvent<HTMLFormElement>) {
        event.preventDefault()
        if (busy || unchanged || !valid) return
        setBusy(true)
        setError('')
        try {
            await request(path, {
                revision: device.revision, hostname, release,
                password: new FormData(event.currentTarget).get('password'),
            })
            saved()
        } catch (cause) {
            setError(cause instanceof RequestError && cause.status === 409 ? '设备信息已变化，请关闭窗口后重新编辑。'
                : cause instanceof RequestError && cause.status === 403 ? '验证失败，请重新验证所有者身份。' : reason(cause))
        } finally {
            setBusy(false)
        }
    }

    return <Dialog title="编辑 QQ 设备" icon={Laptop} busy={busy} close={close}>
        <Form className="dialog-form" onSubmit={submit}>
            <label>设备名称<input name="hostname" required maxLength={64} autoComplete="off"
                value={name} onChange={event => setName(event.target.value)}/>
                <FieldError name="hostname" message="请输入设备名称"/>
                {hostname && !valid && <small className="error">以字母、汉字或数字开头，可包含空格、点、下划线和短横线。</small>}
            </label>
            {device.hostRelease !== device.release && <Toggle checked={release === device.hostRelease}
                change={selected => setRelease(selected ? device.hostRelease : device.release)}
                hint={device.release + ' → ' + device.hostRelease}>同步本次宿主内核版本</Toggle>}
            <small>当前设备为 {device.hostname}。更改将在下次 QQ 核心启动时生效，当前连接会保持在线。</small>
            <OwnerVerification/>
            {error && <p role="alert" className="error">{error}</p>}
            <FormActions cancel={close} busy={busy} disabled={unchanged || !valid} submit="保存"/>
        </Form>
    </Dialog>
}
