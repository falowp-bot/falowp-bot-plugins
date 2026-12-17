import {Button} from '@heroui/react'
import {Power, RotateCw} from 'lucide-react'
import {type SubmitEvent, useContext, useState} from 'react'
import {fetchConsole, reason, RequestError, useResource} from '../../shared/api'
import {Verification} from '../../shared/auth/auth'
import {OwnerVerification} from '../../shared/auth/OwnerVerification'
import {Form, FormActions} from '../../shared/ui/Form'
import {Loading} from '../../shared/ui/Page'
import {Dialog} from '../../shared/ui/PanelDialog'

const path = 'api/settings/ntqq'
const stores = {db: '共享数据库', sqlite: '本地 SQLite', memory: '内存'}
type Runtime = {revision?: string, backend: keyof typeof stores, retentionDays: number}

export function NativeRuntime({accountId}: {accountId: string}) {
    const {data, error, refresh} = useResource<Runtime>(path, undefined, accountId)
    const [revision, setRevision] = useState('')
    const [accepted, setAccepted] = useState(false)
    return <section className="panel security-card">
        <div className="spread">
            <h2><Power/>NTQQ 核心</h2>
            <Button variant="outline" size="sm" isDisabled={!data?.revision || accepted}
                    onPress={() => setRevision(data?.revision ?? '')}><RotateCw/>重启核心</Button>
        </div>
        {data ? <>
            <div className="qq-device-grid">
                <div><small>登录账号</small><strong>{accountId}</strong></div>
                <div><small>聊天窗口</small><strong>NTQQ 原生记录</strong></div>
                <div><small>适配器原文</small><strong>{stores[data.backend]}
                    {data.backend !== 'memory' && ' · ' + data.retentionDays + ' 天'}</strong></div>
            </div>
            <p>在「会话 → 会话详情 → 管理聊天记录」中，可分别清理当前私聊或群聊的两份记录。</p>
            {accepted && <p role="status">已提交重启请求，请在概览查看登录状态。</p>}
        </> : <Loading error={error}/>}
        {revision && <RestartDialog accountId={accountId} revision={revision} close={() => {
            setRevision('')
            refresh()
        }} accepted={() => {
            setRevision('')
            setAccepted(true)
        }}/>}
    </section>
}

function RestartDialog({accountId, revision, close, accepted}: {
    accountId: string, revision: string, close: () => void, accepted: () => void
}) {
    const verification = useContext(Verification)
    const [busy, setBusy] = useState(false)
    const [error, setError] = useState('')
    async function submit(event: SubmitEvent<HTMLFormElement>) {
        if (busy) return
        setBusy(true)
        try {
            await fetchConsole(path + '/restart', {
                revision, password: new FormData(event.currentTarget).get('password'),
            }, undefined, accountId)
            accepted()
        } catch (cause) {
            setError(cause instanceof RequestError && cause.status === 409 ? '核心状态已变化，请关闭窗口后重新确认。'
                : cause instanceof RequestError && cause.status === 403 ? '请重新验证所有者身份。' : reason(cause))
        } finally {
            verification?.refresh()
            setBusy(false)
        }
    }

    return <Dialog title="重启 NTQQ 核心？" icon={RotateCw} busy={busy} close={close}>
        <Form className="dialog-form" onSubmit={submit}>
            <p>账号 {accountId} 将暂时离线，正在进行的收发可能中断。重启会应用设备设置，可能需要重新扫码。</p>
            <small>仅重启 QQ 子进程，保留账号目录和聊天记录。机器人服务继续运行。</small>
            <OwnerVerification/>
            {error && <p className="error" role="alert">{error}</p>}
            <FormActions cancel={close} busy={busy} danger submit="确认重启"/>
        </Form>
    </Dialog>
}
