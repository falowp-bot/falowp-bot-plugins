import {Button} from '@heroui/react'
import {Activity, RefreshCw, ShieldCheck} from 'lucide-react'
import {useState, type SubmitEvent} from 'react'
import {reason, request, useResource} from '../../shared/api'
import {OwnerVerification} from '../../shared/auth/OwnerVerification'
import {Form, FormActions} from '../../shared/ui/Form'
import {IconButton} from '../../shared/ui/IconButton'
import {Loading} from '../../shared/ui/Page'
import {Dialog} from '../../shared/ui/PanelDialog'

type Counter = {
    calls: number, failed: number, blocked: number, cancelled: number,
    duration: number, lastCall?: number, lastError?: string, lastFailure?: number
}
type Snapshot = {restriction?: string, requests: Record<string, Counter>}
const path = 'api/settings/requests'
const time = (value?: number) => value ? new Date(value).toLocaleString('zh-CN', {hour12: false}) : '—'

export function RequestDiagnostics({accountId}: {accountId?: string}) {
    return <section className="panel security-card">
        {accountId ? <SnapshotView accountId={accountId}/> : <p>QQ 连接后可查看本次会话的请求记录。</p>}
    </section>
}

function SnapshotView({accountId}: {accountId: string}) {
    const {data, busy, error, refresh} = useResource<Snapshot>(path, undefined, accountId)
    const [revision, setRevision] = useState('')
    const rows = Object.entries(data?.requests ?? {}).sort(([, a], [, b]) => b.failed - a.failed || b.calls - a.calls)
    return <>
        <div className="spread">
            <h2><Activity/>本次会话的业务请求</h2>
            <IconButton aria-label="刷新请求诊断" size="sm" isDisabled={busy} onPress={refresh}><RefreshCw/></IconButton>
        </div>
        {!data ? <Loading error={error}/> : <>
            {data.restriction && <div className="spread qq-device-pending">
                <p role="alert">账号受限，业务请求已暂停。请先在官方 QQ 完成验证。</p>
                <Button size="sm" variant="outline" onPress={() => setRevision(data.restriction!)}>恢复请求</Button>
            </div>}
            <div className="request-table">
                <table>
                    <thead><tr>
                        {['原生方法', '调用', '失败率', '平均耗时', '拦截', '取消', '最近调用', '最近错误', '失败时间'].map(label =>
                            <th key={label} scope="col">{label}</th>)}
                    </tr></thead>
                    <tbody>{rows.map(([method, item]) => <tr key={method}>
                        <th scope="row">{method}</th>
                        <td>{item.calls}</td>
                        <td>{item.calls ? (100 * item.failed / item.calls).toFixed(1) + '%' : '—'}</td>
                        <td>{item.calls ? Math.round(item.duration / item.calls) + ' ms' : '—'}</td>
                        <td>{item.blocked}</td><td>{item.cancelled}</td>
                        <td>{time(item.lastCall)}</td><td>{item.lastError ?? '—'}</td><td>{time(item.lastFailure)}</td>
                    </tr>)}</tbody>
                </table>
            </div>
            {!rows.length && <p>本次会话还没有业务请求。</p>}
        </>}
        {revision && <ResumeDialog accountId={accountId} revision={revision} close={() => setRevision('')} refresh={refresh}/>}
    </>
}

function ResumeDialog({accountId, revision, close, refresh}: {
    accountId: string, revision: string, close: () => void, refresh: () => void
}) {
    const [busy, setBusy] = useState(false)
    const [error, setError] = useState('')
    async function submit(event: SubmitEvent<HTMLFormElement>) {
        event.preventDefault()
        if (busy) return
        setBusy(true)
        try {
            const password = new FormData(event.currentTarget).get('password')
            await request(path + '/resume', {revision, password}, undefined, accountId)
            close()
            refresh()
        } catch (cause) {
            setError(reason(cause))
        } finally {
            setBusy(false)
        }
    }
    return <Dialog title="恢复 QQ 业务请求" icon={ShieldCheck} busy={busy} close={close}>
        <Form className="dialog-form" onSubmit={submit}>
            <p>请确认 QQ {accountId} 已在官方客户端解除限制。恢复后仅允许新请求，之前被拦截的操作不会自动重发。</p>
            <OwnerVerification/>
            {error && <p role="alert" className="error">{error}</p>}
            <FormActions cancel={close} busy={busy} submit="确认恢复"/>
        </Form>
    </Dialog>
}
