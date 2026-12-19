import {Button, Spinner} from '@heroui/react'
import {Blocks, ArrowLeft, ChevronRight, CodeXml, LockKeyhole, Play, SearchX, Star, History} from 'lucide-react'
import {useState} from 'react'
import {reason, request, RequestError, useResource} from '../../shared/api'
import {OwnerVerification} from '../../shared/auth/OwnerVerification'
import {verifyInvocation, keyError} from '../../shared/auth/auth'
import {all, catalog, titleOf, type Capability} from '../../shared/capabilityCatalog'
import type {Directory} from '../../shared/contacts'
import {usePreferences} from '../../shared/preferences'
import {Check, ChoiceField} from '../../shared/ui/Controls'
import {CopyButton} from '../../shared/ui/CopyButton'
import {Form, FormActions, FieldError} from '../../shared/ui/Form'
import {IconButton} from '../../shared/ui/IconButton'
import {Heading, Loading} from '../../shared/ui/Page'
import {Dialog} from '../../shared/ui/PanelDialog'
import {SearchBox} from '../../shared/ui/SearchBox'
import {format, TargetPicker, useParameters} from './CapabilityInput'
import {CapabilityOutput} from './CapabilityOutput'
import './capabilities.css'

type Account = {accountId?: string, directory?: Directory}
type Inventory = {verification: 'passkey' | 'password', tools: Capability[], allowed: string[], requiresPassword: string[]}
const roles: Record<string, string> = {
    ADMINISTRATOR: '超级管理员', MANAGER: '管理员', ORDINARY_MEMBER: '普通成员',
}
const filters = ['全部', '只读', '写操作']

type Template = {id: string, name: string, input: Record<string, unknown>}

function Templates({items, save, remove, apply, close}: {
    items: Template[], save: (name: string) => void, remove: (name: string) => void,
    apply: (input: Template['input']) => void, close: () => void
}) {
    const [error, setError] = useState('')
    return <Dialog icon={Blocks} title="参数模板" close={close}>
        <Form className="dialog-form" onSubmit={event => {
            event.preventDefault()
            const name = String(new FormData(event.currentTarget).get('name')).trim()
            if (!name) return setError('请输入模板名称')
            if (items.some(item => item.name === name)) return setError('已有同名模板，请换个名称')
            try {
                save(name)
                close()
            } catch (cause) {
                setError((cause as Error).message)
            }
        }}>
            <small>模板仅保留在当前能力页面，离开后清空。套用模板只填写参数，不会切换会话或执行调用</small>
            {items.map(item => <div className="spread" key={item.name}>
                <strong>{item.name}</strong>
                <div className="row">
                    <Button type="button" size="sm" variant="outline" onPress={() => { apply(item.input); close() }}>应用</Button>
                    <Button type="button" size="sm" variant="ghost" onPress={() => remove(item.name)}>删除</Button>
                </div>
            </div>)}
            <label>模板名称<input name="name" maxLength={30} required autoComplete="off"/><FieldError name="name" message="请输入模板名称"/></label>
            {error && <p role="alert" className="error">{error}</p>}
            <FormActions cancel={close} submit="保存当前参数"/>
        </Form>
    </Dialog>
}

function Runner({tool, templates, update, accountId, directory, allowed, verify, passkey, starred, star, executed, back}: Account & {
    templates: Template[], update: (items: Template[]) => void,
    tool: Capability, allowed: boolean, verify: boolean, passkey: boolean, starred: boolean, star: () => void, executed: () => void, back: () => void
}) {
    const [source, setSource] = useState('')
    const [busy, setBusy] = useState(false)
    const [result, setResult] = useState<{value: unknown, elapsed: number}>()
    const [error, setError] = useState('')
    const [pending, setPending] = useState<Record<string, unknown>>()
    const [docs, setDocs] = useState(false)
    const needsTarget = tool.requiresTarget
    function clear() {
        setError('')
        setResult(undefined)
    }
    const [managing, manage] = useState(false)
    const {editor, read, load} = useParameters(tool.inputSchema, clear)

    function submit() {
        clear()
        try {
            const params = read()
            if (verify) setPending(params)
            else void run(params)
        } catch (cause) {
            setError((cause as Error).message)
        }
    }

    async function run(params: Record<string, unknown>, password?: string) {
        if (busy || !allowed) return
        setPending(undefined)
        setBusy(true)
        const start = performance.now()
        try {
            const invocation = {
                id: tool.id, input: params, ...(needsTarget ? {sourceId: source.trim(), accountId} : {}),
            }
            const body = verify && passkey ? await verifyInvocation(invocation) : {...invocation, password}
            const data = await request('api/invoke', body)
            executed()
            setResult({value: data, elapsed: Math.round(performance.now() - start)})
        } catch (cause) {
            if (cause instanceof DOMException && passkey) setError(keyError(cause))
            else if (tool.readOnly || (cause instanceof RequestError && cause.failureReason)) setError(reason(cause))
            else setError(reason(cause) + '，重试前请先确认操作是否生效')
        } finally {
            setBusy(false)
        }
    }

    return <article className="runner">
        <Button variant="ghost" size="sm" className="catalog-back" onPress={back}><ArrowLeft/>返回列表</Button>
        <div className="spread">
            <div className="row">
                <span className={'pill ' + (tool.readOnly ? 'good' : 'warning')}>{tool.readOnly ? '只读' : '写操作'}</span>
                <small>{roles[tool.auth] || tool.auth}</small>
            </div>
            <div className="row">
                <IconButton size="sm" aria-label={starred ? '取消收藏' : '收藏能力'} onPress={star}>
                    <Star fill={starred ? 'currentColor' : 'none'}/>
                </IconButton>
                <Button variant="ghost" size="sm" onPress={() => setDocs(true)}><CodeXml/>接口说明</Button>
            </div>
        </div>
        <h2>{titleOf(tool).split(/[，；]/)[0]}</h2>
        <div className="row"><code>{tool.id}</code><CopyButton text={tool.id}/></div>
        {docs && <Dialog icon={Blocks} title="接口说明" close={() => setDocs(false)}>
            <p>{tool.desc}</p>
            <strong>输入参数</strong><pre>{format(tool.inputSchema)}</pre>
            <strong>返回结构</strong><pre>{format(tool.outputSchema)}</pre>
        </Dialog>}
        {!allowed ? <div className="locked">
            <LockKeyhole/>未授权
        </div> : <>
            <fieldset disabled={busy}>
                {needsTarget && <TargetPicker directory={directory} source={source} change={value => {
                    setSource(value)
                    clear()
                }}/>}
                {editor}
                {editor && <Button size="sm" variant="ghost" onPress={() => manage(true)}>参数模板</Button>}
                {managing && <Templates items={templates.filter(item => item.id === tool.id)}
                    save={name => update([...templates, {id: tool.id, name, input: read()}])}
                    remove={name => update(templates.filter(item => item.id !== tool.id || item.name !== name))}
                    apply={load} close={() => manage(false)}/>}
            </fieldset>
            <div className="execute row">
                {verify && <small><LockKeyhole/>{passkey ? '需验证通行密钥' : '需确认操作'}</small>}
                <Button isDisabled={busy || needsTarget && (!source.trim() || !accountId)} onPress={submit}>
                    {busy ? <Spinner size="sm"/> : <Play/>}{busy ? '执行中' : '执行调用'}
                </Button>
            </div>
            {error && <p role="alert" className="error">{error}</p>}
            <CapabilityOutput schema={tool.outputSchema} result={result} busy={busy}/>
        </>}
        {pending && <Dialog icon={Blocks} title={passkey ? '验证通行密钥' : '确认调用'} close={() => setPending(undefined)}>
            <p>管理台将以服务身份执行「{titleOf(tool)}」，请核对目标和参数</p>
            {needsTarget && <p>QQ {accountId} · 目标 {source.trim()}</p>}
            <pre>{format(pending)}</pre>
            <Form className="dialog-form" onSubmit={event => {
                event.preventDefault()
                if (passkey) return void run(pending)
                const password = new FormData(event.currentTarget).get('password')
                void run(pending, typeof password === 'string' ? password : undefined)
            }}>
                {!passkey && <OwnerVerification/>}
                <FormActions cancel={() => setPending(undefined)} danger submit="确认执行" busy={busy}/>
            </Form>
        </Dialog>}
    </article>
}

function Browser({data, accountId, directory}: Account & {data: Inventory}) {
    const [templates, update] = useState<Template[]>([])
    const [query, setQuery] = useState('')
    const [category, setCategory] = useState(all.key)
    const [filter, setFilter] = useState('全部')
    const [showLocked, setShowLocked] = useState(!data.allowed.length)
    const [selected, setSelected] = useState('')
    const [detail, setDetail] = useState(false)
    const allowed = new Set(data.allowed)
    const favorites = usePreferences('qq-native-favorite-tools')
    const recent = usePreferences('qq-native-recent-tools')
    const groups = catalog(data.tools)
    const words = query.toLowerCase().trim().split(/\s+/)
    const results = groups.map(group => ({...group, tools: group.tools.filter(tool => {
        if (!showLocked && !allowed.has(tool.id)) return false
        if (filter !== '全部' && tool.readOnly !== (filter === '只读')) return false
        const text = [group.name, titleOf(tool), tool.id].join(' ').toLowerCase()
        return words.every(word => text.includes(word))
    })}))
    const visible = results.flatMap(group => group.tools)
    const pick = (ids: string[]) => ids.flatMap(id => visible.filter(tool => tool.id === id))
    const categories = [{...all, tools: visible},
        {key: '__favorites', name: '我的收藏', tools: pick(favorites.values), icon: Star},
        {key: '__recent', name: '最近调用', tools: pick(recent.values), icon: History},
        ...results.filter(group => group.tools.length || group.key === category)]
    const active = categories.find(group => group.key === category) ?? categories[0]
    const current = active.tools.find(tool => tool.id === selected) ?? active.tools[0]

    function reset() {
        setQuery('')
        setShowLocked(!allowed.size)
        setFilter('全部')
        setCategory(all.key)
    }

    return <div className={'tools' + (detail && current ? ' show-detail' : '')}>
        <aside className="category-list" aria-label="能力分类">
            <strong>能力分类</strong>
            {categories.map(({key, name, icon: Icon, tools}) =>
                <button key={key} aria-pressed={key === active.key} onClick={() => setCategory(key)}>
                    <Icon/>{name}<small>{tools.length}</small>
                </button>)}
            {data.allowed.length < data.tools.length && <Check className="include-locked" checked={showLocked} change={setShowLocked}>显示未授权能力</Check>}
        </aside>
        <div className="browser-list">
            <div className="narrow-filters">
                <ChoiceField compact label="能力分类" value={active.key} change={setCategory}
                    options={categories.map(({key, name, tools}) => ({value: key, label: name + ' · ' + tools.length}))}/>
                {data.allowed.length < data.tools.length && <Check className="include-locked" checked={showLocked} change={setShowLocked}>含未授权</Check>}
            </div>
            <SearchBox label="搜索名称、分类或 ID" value={query} change={value => {
                setQuery(value)
                setCategory(all.key)
            }}/>
            <div className="switcher">
                {filters.map(label => <Button key={label} variant="ghost" aria-pressed={filter === label}
                                             onPress={() => setFilter(label)}>{label}</Button>)}
            </div>
            <div className="catalog" key={active.key + filter + query}>
                {active.tools.map(tool => <button type="button" key={tool.id} aria-pressed={current === tool}
                                                  onClick={() => { setSelected(tool.id); setDetail(matchMedia('(max-width: 780px)').matches) }}>
                    <span><strong>{titleOf(tool).split(/[，；]/)[0]}</strong><small>{tool.id}</small></span>
                    {!allowed.has(tool.id) ? <LockKeyhole aria-label="未授权"/> :
                        <span className={'access ' + (tool.readOnly ? 'good' : 'warning')}>{tool.readOnly ? '只读' : '写操作'}</span>}
                    <ChevronRight/>
                </button>)}
                {!current && <div className="center"><SearchX/>没有匹配的能力
                    <Button variant="ghost" onPress={reset}>清除筛选</Button>
                </div>}
            </div>
        </div>
        {current && <Runner key={current.id + (current.requiresTarget ? accountId : '')} tool={current}
                           templates={templates} update={update}
                           allowed={allowed.has(current.id)} accountId={accountId} directory={directory}
                           starred={favorites.values.includes(current.id)} star={() => favorites.toggle(current.id)}
                           executed={() => recent.recent(current.id)} passkey={data.verification === 'passkey'}
                           verify={data.requiresPassword.includes(current.id)} back={() => setDetail(false)}/>}
    </div>
}

export function Capabilities(account: Account) {
    const resource = useResource<Inventory>('api/capabilities')
    return <>
        <Heading title="能力调用" resource={resource}/>
        {resource.data ? <Browser data={resource.data} {...account}/> : <Loading error={resource.error}/>}
    </>
}
