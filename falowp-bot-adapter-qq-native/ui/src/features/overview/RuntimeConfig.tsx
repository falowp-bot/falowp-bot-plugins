import {Button} from '@heroui/react'
import {ChevronRight, LockKeyhole, RefreshCw, SlidersHorizontal} from 'lucide-react'
import {useState, type SubmitEvent} from 'react'
import {reason, request, RequestError, useResource} from '../../shared/api'
import {OwnerVerification} from '../../shared/auth/OwnerVerification'
import {ChoiceField} from '../../shared/ui/Controls'
import {Form, FormActions} from '../../shared/ui/Form'
import {IconButton} from '../../shared/ui/IconButton'
import {Loading} from '../../shared/ui/Page'
import {PanelDialog, MenuNote} from '../../shared/ui/PanelDialog'
import {SearchBox} from '../../shared/ui/SearchBox'
import './runtime-config.css'

type Setting = {key: string, value?: string | null, original?: string | null}
const sections: Record<string, string> = {system: '系统', adapter: '适配器', plugin: '插件'}

function parse(raw: string) {
    return JSON.parse(raw, (_, value) => {
        if (typeof value === 'number' && (!Number.isFinite(value) || Number.isInteger(value) && !Number.isSafeInteger(value))) {
            throw new Error('数值超出浏览器精度范围，请使用字符串 ID。')
        }
        return value
    })
}

function display(raw: string) {
    try {
        const value = parse(raw)
        return typeof value === 'string' ? value || '""' : JSON.stringify(value, null, 2)
    } catch {
        return raw
    }
}

function Edit({item, back, saved}: {item: Setting, back: () => void, saved: () => void}) {
    const raw = item.value!
    const string = raw.startsWith('"')
    const autoRead = item.key === 'bot.adapter.qqNative.autoRead'
    const boolean = raw === 'true' || raw === 'false'
    const [draft, setDraft] = useState(() => string ? JSON.parse(raw) as string : display(raw))
    const [proposal, setProposal] = useState<string>()
    const [busy, setBusy] = useState(false)
    const [error, setError] = useState('')
    const [conflict, setConflict] = useState(false)
    const reviewing = proposal !== undefined
    const reset = proposal === 'null'
    function compare() {
        setError('')
        try {
            const proposed = string ? draft : parse(draft)
            const current = parse(raw)
            if (proposed === null) return setError('请使用恢复启动值来清除运行时覆盖。')
            if (current !== null && (typeof proposed !== typeof current || Array.isArray(proposed) !== Array.isArray(current))) {
                return setError('请保持原配置的数据类型。')
            }
            if (JSON.stringify(proposed) === JSON.stringify(current)) return setError('配置值没有变化。')
            setProposal(JSON.stringify(proposed))
        } catch (cause) {
            setError(cause instanceof SyntaxError ? '请输入有效的 JSON 值。' : (cause as Error).message)
        }
    }
    async function submit(event: SubmitEvent<HTMLFormElement>) {
        event.preventDefault()
        if (busy || conflict) return
        if (!reviewing) return compare()
        const password = new FormData(event.currentTarget).get('password')
        setBusy(true)
        setError('')
        try {
            await request('api/invoke', {
                id: 'system.config.update', input: {key: item.key, value: parse(proposal)}, expected: raw, password,
            })
            saved()
        } catch (cause) {
            if (cause instanceof RequestError && cause.status === 409 && !cause.failureReason) {
                setConflict(true)
                setError('配置已被其他操作修改。请返回列表刷新后重新比对。')
            } else setError(cause instanceof RequestError && cause.status === 403 ? '请检查管理密码或配置权限。' : reason(cause))
        } finally {
            setBusy(false)
        }
    }
    function previous() {
        if (reviewing && !conflict) {
            setProposal(undefined)
            setError('')
        } else back()
    }
    return <PanelDialog title={reviewing ? '确认配置变更' : '编辑配置'} icon={SlidersHorizontal} busy={busy}
        caption="仅当前进程生效，重启后恢复文件配置" wide close={back} back={previous}>
        <Form className="dialog-form config-view" onSubmit={submit}>
            <code>{item.key}</code>
            {reviewing ? <>
                <div className="config-diff">
                    <div><strong>修改前</strong><pre>{display(raw)}</pre></div>
                    <div><strong>{reset ? '恢复启动值' : '修改后'}</strong><pre>{display(reset ? item.original! : proposal)}</pre></div>
                </div>
                {!conflict && <OwnerVerification/>}
            </> : <>
                <div className="config-source"><small>当前生效值</small><pre>{display(raw)}</pre></div>
                {autoRead ? <ChoiceField label="会话已读时机" value={draft} change={setDraft} options={[
                    {value: boolean ? 'false' : 'ON_REPLY', label: '回复成功后已读'},
                    {value: boolean ? 'true' : 'IMMEDIATE', label: '收到消息立即已读'},
                ]}/> : boolean ? <ChoiceField label="新值" value={draft} change={setDraft} options={[
                    {value: 'true', label: '开启 · true'}, {value: 'false', label: '关闭 · false'},
                ]}/> : <label>{string ? '新值（文本）' : '新值（JSON）'}
                    <textarea spellCheck={false} rows={string ? 2 : 5} value={draft} onChange={e => setDraft(e.target.value)}/>
                </label>}
                {item.original != null && item.original !== raw &&
                    <Button type="button" variant="outline" onPress={() => { setError(''); setProposal('null') }}>恢复启动值</Button>}
            </>}
            {error && <p role="alert" className="error">{error}</p>}
            <FormActions cancel={previous} busy={busy} cancelLabel={reviewing && !conflict ? '返回编辑' : '返回列表'}
                submit={conflict ? undefined : reviewing ? '确认生效' : '比对修改'}/>
        </Form>
    </PanelDialog>
}

export function RuntimeConfig({back}: {back: () => void}) {
    const entries = useResource<Setting[]>('api/settings/config')
    const [query, setQuery] = useState('')
    const [selected, select] = useState<Setting>()
    const [note, setNote] = useState('')
    const grouped = new Map<string, Setting[]>()
    for (const item of entries.data ?? []) {
        const group = item.key.split('.')[1]
        const title = sections[group] ?? group
        if (!(title + ' ' + item.key).toLowerCase().includes(query.toLowerCase().trim())) continue
        if (!grouped.has(title)) grouped.set(title, [])
        grouped.get(title)!.push(item)
    }
    function reload() {
        select(undefined)
        entries.refresh()
    }
    if (selected) return <Edit item={selected} back={reload} saved={() => {
        setNote(selected.key + ' 已更新')
        reload()
    }}/>
    return <PanelDialog title="修改运行时配置" icon={SlidersHorizontal} caption="选择要编辑的配置项" wide close={back} back={back}>
        <div className="config-view">
            <div className="row">
                <SearchBox label="搜索配置路径或分类" value={query} change={setQuery}/>
                <IconButton size="sm" aria-label="刷新配置" isDisabled={entries.busy}
                        onPress={() => { setNote(''); reload() }}><RefreshCw/></IconButton>
            </div>
            <MenuNote>{note}</MenuNote>
            {entries.busy || !entries.data ? <Loading error={entries.error}/> :
                !grouped.size ? <p className="center">没有匹配的配置</p> :
                <div className="config-list">{Array.from(grouped, ([title, items]) => <section key={title}>
                    <h3>{title}</h3>
                    {items.map(item => <button key={item.key} disabled={item.value == null} onClick={() => {
                        setNote('')
                        select(item)
                    }}>
                        <span>{item.key}</span>
                        <code>{item.value == null ? '已隐藏' : display(item.value).replace(/\s+/g, ' ')}</code>
                        {item.value == null ? <LockKeyhole aria-label="敏感配置"/> : <ChevronRight/>}
                    </button>)}
                </section>)}</div>}
        </div>
    </PanelDialog>
}
