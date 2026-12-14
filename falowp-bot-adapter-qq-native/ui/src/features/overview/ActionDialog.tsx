import {Button} from '@heroui/react'
import {Check, CircleStop, ImagePlus, Play, Plus, ShieldCheck} from 'lucide-react'
import {createContext, useContext, useState, type FormEvent} from 'react'
import {reason, request, RequestError, useResource} from '../../shared/api'
import {OwnerVerification} from '../../shared/auth/OwnerVerification'
import {IsOwner} from '../../shared/auth/auth'
import {requiresTarget, type Capability} from '../../shared/capabilityCatalog'
import {ChoiceField} from '../../shared/ui/Controls'
import {Form, FormActions, FieldError} from '../../shared/ui/Form'
import {Loading} from '../../shared/ui/Page'
import {PanelDialog} from '../../shared/ui/PanelDialog'
import {TaskPicker} from './TaskPicker'

export type Action = {id: string, title: string, input?: object, detail?: string, danger?: boolean}
type Catalog = {tools: Capability[], allowed: string[]}

export const SystemActions = createContext<(action: Action) => void>(() => {})

export function OwnerAction({action}: {action: Action}) {
    const choose = useContext(SystemActions)
    const owner = useContext(IsOwner)
    if (!owner) return null
    const Icon = action.danger ? CircleStop : action.id === 'system.task.create' ? Plus : Play
    return <Button variant={action.danger ? 'ghost' : 'primary'} className={action.danger ? 'menu-danger' : ''}
        size="sm" onPress={() => choose(action)}><Icon/>{action.title}</Button>
}

async function avatar(file: File) {
    if (!file.type.startsWith('image/') || file.size > 10 * 1024 * 1024) throw new Error('请选择 10 MB 以内的图片。')
    const bitmap = await createImageBitmap(file)
    try {
        const canvas = document.createElement('canvas')
        canvas.width = canvas.height = 480
        const size = Math.min(bitmap.width, bitmap.height)
        const context = canvas.getContext('2d')
        if (!context) throw new Error('无法处理图片。')
        context.drawImage(bitmap, (bitmap.width - size) / 2, (bitmap.height - size) / 2, size, size, 0, 0, 480, 480)
        return canvas.toDataURL('image/jpeg', 0.83)
    } finally {
        bitmap.close()
    }
}

function TaskFields() {
    const {data, error} = useResource<Catalog>('api/capabilities')
    const [selected, select] = useState('')
    const tools = data?.tools.filter(item => data.allowed.includes(item.id) && !item.id.startsWith('system.task.')) ?? []
    const tool = tools.find(item => item.id === selected)
    if (!data) return <Loading error={error}/>
    return <>
        <TaskPicker tools={tools} selected={selected} select={select}/>
        {tool && requiresTarget(tool.id) && <label>会话目标<input required name="sourceId" placeholder="群号或好友 QQ 号"/><FieldError name="sourceId" message="请输入会话目标"/></label>}
        <label>调度表达式<input name="cron" placeholder="0 30 8 * * *" required/>
            <FieldError name="cron" message="请输入调度表达式"/>
            <small>按服务端时区依次填写秒、分、时、日、月、星期。</small></label>
        <label>调用参数<textarea key={selected} name="params" defaultValue="{}" required rows={3}/>
            <FieldError name="params" message="请输入 JSON 参数"/>
            {tool && <small>可用参数 {Object.keys(tool.inputSchema.properties ?? {}).join('、') || '无'}</small>}
        </label>
        <small>任务仅本次运行有效，按计划执行时无需再次确认。不要在参数中填写密码或密钥。</small>
    </>
}

const statuses = [
    ['ONLINE', '在线', '#18a268'], ['AWAY', '离开', '#efa329'], ['BUSY', '忙碌', '#d95452'],
    ['DND', '请勿打扰', '#9366cf'], ['STEALTH', '隐身', '#8492a7'], ['Q_ME', 'Q 我吧', '#3987ef'],
]

function StatusPicker() {
    return <fieldset className="status-picker">
        <legend>选择在线状态</legend>
        {statuses.map(([value, label, color]) => <label key={value}>
            <input type="radio" name="onlineStatus" required value={value}/>
            <i style={{background: color}}/>{label}<Check/>
        </label>)}
        <FieldError name="onlineStatus" message="请选择在线状态"/>
    </fieldset>
}

function TextEditor({signature = false}: {signature?: boolean}) {
    const [value, change] = useState('')
    const max = signature ? 60 : 2000
    return <label>
        <span className="spread">{signature ? '新签名' : '说说正文'}<small>{value.length} / {max}</small></span>
        <textarea name={signature ? 'longNick' : 'content'} rows={signature ? 3 : 5} maxLength={max} required
            placeholder={signature ? '写下你的个性签名' : '分享这一刻…'} value={value} onChange={e => change(e.target.value)}/>
        <FieldError name={signature ? 'longNick' : 'content'} message={signature ? '请输入签名' : '请输入说说正文'}/>
    </label>
}

export function ActionDialog({action, accountId, close, done}: {
    action: Action, accountId?: string, close: () => void, done: () => void
}) {
    const [busy, setBusy] = useState(false)
    const [error, setError] = useState('')
    const [image, setImage] = useState('')
    const [encoding, setEncoding] = useState(false)
    const {id, title, detail} = action
    async function submit(event: FormEvent<HTMLFormElement>) {
        event.preventDefault()
        if (busy || encoding) return
        const form = new FormData(event.currentTarget)
        const password = form.get('password')
        const sourceId = form.get('sourceId') || undefined
        form.delete('password')
        form.delete('sourceId')
        let input: object = action.input ?? Object.fromEntries(form)
        try {
            if (id === 'system.task.create') {
                if (!form.get('capabilityId')) return setError('请先选择执行能力。')
                const params = JSON.parse(String(form.get('params')))
                if (!params || typeof params !== 'object' || Array.isArray(params)) {
                    return setError('任务参数需要填写 JSON 对象。')
                }
                input = {capabilityId: form.get('capabilityId'), cron: form.get('cron'), input: params}
            }
            if (id === 'qqnative.setQQAvatar') input = {file: 'base64://' + image.split(',')[1]}
            setBusy(true)
            setError('')
            const result = await request<{cancelled?: boolean}>('api/invoke', {id, input, accountId, password, sourceId})
            if (result?.cancelled === false) setError('任务已结束或不存在，请刷新列表。')
            else done()
        } catch (cause) {
            setError(cause instanceof SyntaxError ? '请检查 JSON 参数格式。'
                : cause instanceof RequestError && cause.status === 403 ? '请检查管理密码和能力权限。' : reason(cause))
        } finally {
            setBusy(false)
        }
    }
    return <PanelDialog title={title} icon={ShieldCheck} busy={busy} close={close} back={close}
        caption={accountId ? 'QQ ' + accountId : id.startsWith('system.task.') ? '定时任务' : '已加载组件'}>
        <Form className="dialog-form" onSubmit={submit}>
            {detail && <p className="menu-callout">{detail}</p>}
            {id === 'system.task.create' && <TaskFields/>}
            {id === 'qqnative.setOnlineStatus' && <StatusPicker/>}
            {id === 'qqnative.setSelfLongNick' && <TextEditor signature/>}
            {id === 'qqnative.setQQAvatar' && <>
                <label className="picture-drop">
                    {image ? <img className="avatar-preview" src={image} alt="新头像预览"/> : <ImagePlus/>}
                    <strong>{encoding ? '正在处理图片' : image ? '重新选择头像' : '选择头像'}</strong>
                    <small>PNG、JPEG 或 WebP，最大 10 MB，自动居中裁切</small>
                    <input aria-label="选择头像" type="file" disabled={encoding} accept="image/jpeg,image/png,image/webp" onChange={async e => {
                        const file = e.target.files?.[0]
                        if (!file) return
                        e.target.value = ''
                        setImage('')
                        setError('')
                        setEncoding(true)
                        try {
                            setImage(await avatar(file))
                        } catch {
                            setError('请选择可读取的图片，大小不超过 10 MB。')
                        } finally {
                            setEncoding(false)
                        }
                    }}/>
                </label>
            </>}
            {id === 'qqnative.publishQzonePost' && <>
                <TextEditor/>
                <ChoiceField name="visibility" label="可见范围" defaultValue="SELF" options={[
                    {value: 'SELF', label: '仅自己'}, {value: 'FRIENDS', label: '好友可见'}, {value: 'PUBLIC', label: '公开'},
                ]}/>
            </>}
            <OwnerVerification/>
            {error && <p className="error" role="alert">{error}</p>}
            <FormActions cancel={close} busy={busy} danger={action.danger} submit={'确认' + title}
                disabled={encoding || id === 'qqnative.setQQAvatar' && !image}/>
        </Form>
    </PanelDialog>
}
