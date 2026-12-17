import {Button} from '@heroui/react'
import {LogOut, MonitorSmartphone} from 'lucide-react'
import {useState, type SubmitEvent} from 'react'
import {useSystemTime} from '../../shared/time'
import {reason, request, RequestError, useResource} from '../../shared/api'
import {OwnerVerification} from '../../shared/auth/OwnerVerification'
import type {Access} from '../../shared/auth/auth'
import {Form, FormActions} from '../../shared/ui/Form'
import {Loading} from '../../shared/ui/Page'
import {Dialog} from '../../shared/ui/PanelDialog'
import {methods} from './settings'

type Device = {id: string, current: boolean, device: string, address: string, access: Access, created: number}
export function Devices() {
    const {dateTime} = useSystemTime()
    const {data, error, refresh} = useResource<Device[]>('api/settings/devices', 15000)
    const [target, setTarget] = useState<Device | 'others'>()
    const [busy, setBusy] = useState(false)
    const [failure, setFailure] = useState('')
    function close() {
        if (busy) return
        setTarget(undefined)
        setFailure('')
    }
    async function terminate(event: SubmitEvent<HTMLFormElement>) {
        event.preventDefault()
        if (busy || !target) return
        setBusy(true)
        setFailure('')
        try {
            await request('api/settings', {
                action: target === 'others' ? 'terminateOthers' : 'terminate',
                id: target === 'others' ? undefined : target.id,
                password: new FormData(event.currentTarget).get('password'),
            })
            setTarget(undefined)
            refresh()
        } catch (cause) {
            setFailure(cause instanceof RequestError && cause.status === 403 ? '管理密码不正确。' : reason(cause))
        } finally {
            setBusy(false)
        }
    }
    return <section className="panel security-card devices">
        <div className="spread"><h2><MonitorSmartphone/>登录设备</h2>
            <Button variant="outline" size="sm" isDisabled={!data || data.length < 2} onPress={() => setTarget('others')}><LogOut/>退出其他设备</Button>
        </div>
        {!data ? <Loading error={error}/> : data.map(item => <div className="security-entry row" key={item.id}>
            <div><strong>{item.device}</strong><small>{item.access.name} · {methods[item.access.method]} · {item.address}</small>
                <small>{dateTime(item.created)} 登录 · {dateTime(item.access.expiresAt)} 到期</small></div>
            {item.current ? <span className="pill good">当前设备</span>
                : <Button size="sm" variant="outline" onPress={() => setTarget(item)}><LogOut/>退出</Button>}
        </div>)}
        {target && <Dialog icon={LogOut} tone="orange" busy={busy} title="远程退出" close={close}>
            <p>确认退出{target === 'others' ? '其他所有设备' : target.access.name + ' 的 ' + target.device + '（' + target.address + '）'}？QQ 会保持在线。</p>
            <Form className="dialog-form" onSubmit={terminate}>
                <OwnerVerification/>
                {failure && <p role="alert" className="error">{failure}</p>}
                <FormActions cancel={close} busy={busy} danger submit="确认退出"/>
            </Form>
        </Dialog>}
    </section>
}
