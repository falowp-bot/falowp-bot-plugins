import {useState} from 'react'
import {useResource} from '../../shared/api'
import type {Capability} from '../../shared/capabilityCatalog'
import type {Contact} from '../../shared/contacts'
import {Check, ChoiceField, Toggle} from '../../shared/ui/Controls'
import {Loading} from '../../shared/ui/Page'
import {SearchBox} from '../../shared/ui/SearchBox'
import type {Policy} from './settings'

export function PolicyFields({policy}: {policy: Policy}) {
    const [minutes, setMinutes] = useState(policy.minutes)
    const [idle, setIdle] = useState(policy.idle)
    return <>
        <ChoiceField label="登录有效期" name="minutes" value={String(minutes)} change={value => {
            const next = Number(value)
            setMinutes(next)
            if (idle > next) setIdle(next)
        }} options={[15, 30, 60, 120, 480].map(n => ({value: String(n), label: n < 60 ? n + ' 分钟' : n / 60 + ' 小时'}))}/>
        <ChoiceField label="无操作自动退出" name="idle" value={String(idle)} change={value => setIdle(Number(value))}
            options={[0, 5, 10, 15, 30].filter(n => n <= minutes).map(n => ({value: String(n), label: n ? n + ' 分钟' : '关闭'}))}/>
        <Toggle name="passkeys" initial={policy.passkeys}>允许通行密钥登录</Toggle>
        <small>策略变更会退出其他设备。本次登录的有效期保持不变。</small>
    </>
}

type Selection = {values: string[], change: (values: string[]) => void}
function Choices({items, values, change}: Selection & {items: {id: string, label: string}[]}) {
    const [query, setQuery] = useState('')
    const options = new Map(items.map(item => [item.id, item.label]))
    for (const id of values) if (!options.has(id)) options.set(id, '已选 · 当前不可用')
    const choices = Array.from(options).filter(([id, label]) => (label + ' ' + id).toLowerCase().includes(query.trim().toLowerCase()))
    return <>
        <div className="spread"><SearchBox value={query} change={setQuery} label="搜索名称或 ID"/><small>已选 {values.length}</small></div>
        <div className="scope-choices">{choices.map(([id, label]) =>
            <Check key={id} checked={values.includes(id)} change={on =>
                change(on ? [...values, id] : values.filter(value => value !== id))}>
                {label}<small>{id}</small>
            </Check>)}
            {!choices.length && <small>暂无匹配项</small>}
        </div>
    </>
}

export function ChatScope({accountId, ...selection}: Selection & {accountId: string}) {
    const groups = useResource<Contact[]>('api/contacts/groups', undefined, accountId)
    const friends = useResource<Contact[]>('api/contacts/friends', undefined, accountId)
    const items = (['groups', 'friends'] as const).flatMap(kind =>
        ((kind === 'groups' ? groups : friends).data ?? []).map(peer => ({
            id: [accountId, kind, peer.id].join('/'),
            label: (kind === 'groups' ? '群聊 · ' : '私聊 · ') + (peer.remark || peer.name || peer.id),
        })))
    return <>{(groups.error || friends.error) && <small className="error">{groups.error || friends.error}</small>}
        <Choices items={items} {...selection}/></>
}

export function CapabilityScope({passkey, ...selection}: Selection & {passkey: boolean}) {
    const {data, error} = useResource<{tools: Capability[], delegable: string[]}>('api/capabilities')
    if (!data) return <Loading error={error}/>
    const items = data.tools.filter(tool => data.delegable.includes(tool.id) && (passkey || tool.readOnly))
        .map(tool => ({id: tool.id, label: (tool.readOnly ? '只读 · ' : '写入 · ') + tool.name}))
    return <Choices items={items} {...selection}/>
}
