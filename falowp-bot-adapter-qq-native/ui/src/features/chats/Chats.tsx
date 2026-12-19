import {Button} from '@heroui/react'
import {BellOff, MessagesSquare, RefreshCw, Users, Pin} from 'lucide-react'
import {useEffect, useLayoutEffect, useRef, useState} from 'react'
import {useSystemTime} from '../../shared/time'
import {request, RequestError} from '../../shared/api'
import {keyOf, nameOf, type Directory, type ChatFilter, type Peer} from '../../shared/contacts'
import {usePreferences} from '../../shared/preferences'
import {Avatar} from '../../shared/ui/Avatar'
import {IconButton} from '../../shared/ui/IconButton'
import {Loading} from '../../shared/ui/Page'
import {SearchBox} from '../../shared/ui/SearchBox'
import {labels, upload, type Attachment} from './ChatAttachments'
import {ChatWindow, type Draft} from './ChatWindow'
import {historyVersion} from './useHistory'
import './chat.css'

const tabs = {recent: '最近', friends: '私聊', groups: '群聊'} as const
type ChatProps = {accountId: string, target?: string, directory: Directory, connected: boolean, active: boolean}

export function Chats({accountId, directory, connected, target, active}: ChatProps) {
    const {previewTime} = useSystemTime()
    const [tab, setTab] = useState<ChatFilter>('recent')
    const [query, setQuery] = useState('')
    const inbox = useRef<HTMLElement>(null)
    useEffect(() => {
        if (!active) return
        function shortcut(event: KeyboardEvent) {
            if ((event.metaKey || event.ctrlKey) && event.key.toLowerCase() === 'k' && inbox.current?.clientWidth) {
                event.preventDefault()
                inbox.current.querySelector('input')?.select()
            }
        }
        window.addEventListener('keydown', shortcut)
        return () => window.removeEventListener('keydown', shortcut)
    }, [active])
    const muted = usePreferences('qq-native-muted-' + accountId)
    const pins = usePreferences('qq-native-pins-' + accountId)
    const [limit, setLimit] = useState(50)
    const [selected, select] = useState(target)
    const mounted = useRef(true)
    useEffect(() => {
        mounted.current = true
        return () => { mounted.current = false }
    }, [])
    const [drafts, setDrafts] = useState<Record<string, Draft>>({})
    const {friends, groups, recent, peers, refresh, changes} = directory
    const previousChanges = useRef(changes)
    // 清理历史后丢弃旧回执和引用，保留未发送的文字、附件和提及
    useLayoutEffect(() => {
        const previous = previousChanges.current
        previousChanges.current = changes
        setDrafts(current => {
            const stale = Object.keys(current).filter(key => (current[key].receipt || current[key].reply)
                && historyVersion(previous[key]) !== historyVersion(changes[key]))
            if (!stale.length) return current
            const next = {...current}
            for (const key of stale) next[key] = {...next[key], receipt: undefined, reply: undefined}
            return next
        })
    }, [changes])
    useLayoutEffect(() => {
        if (target === undefined) return
        setTab('recent')
        setQuery('')
        setLimit(50)
        if (target || !matchMedia('(min-width: 781px)').matches) select(target)
        inbox.current?.querySelector('.threads')?.scrollTo(0, 0)
    }, [target])
    const previews = new Map(recent.data?.map(item => [keyOf(item), item]))
    for (const [key, draft] of Object.entries(drafts)) {
        const sent = draft.receipt
        const item = peers.get(key)
        if (item && sent && sent.time >= (previews.get(key)?.time ?? 0)) {
            previews.set(key, {id: item.id, kind: item.kind, time: sent.time, preview: sent.text ?? '', sender: '我'})
        }
    }
    const peer = selected ? peers.get(selected) : undefined
    const source = {friends, groups, recent}[tab]
    const waiting = tab === 'recent' && (friends.busy || groups.busy)
    const match = query.trim().toLowerCase()
    const filtered = Array.from(peers.keys()).filter(key => {
        const item = peers.get(key)!
        return (tab === 'recent' ? previews.has(key) || pins.values.includes(key) : item.kind === tab)
            && [item.name, item.remark, item.id].join(' ').toLowerCase().includes(match)
    }).sort((a, b) => Number(pins.values.includes(b)) - Number(pins.values.includes(a)) ||
        (previews.get(b)?.time ?? 0) - (previews.get(a)?.time ?? 0))

    const first = filtered[0]
    useEffect(() => {
        if (active && selected === undefined && first && !waiting && !recent.busy && matchMedia('(min-width: 781px)').matches) {
            select(first)
        }
    }, [active, first, selected, waiting, recent.busy])

    function edit(key: string, patch: Partial<Draft>) {
        setDrafts(previous => ({...previous, [key]: {...(previous[key] ?? {text: ''}), ...patch}}))
    }

    async function send(target: Peer) {
        const key = keyOf(target)
        const draft = drafts[key]
        if (!connected || !draft || draft.sending || draft.text.length > 2000) return
        const files = draft.attachments ?? []
        if (!draft.text.trim() && !files.length) return
        const {kind, id} = target
        function confirmed(result: {id: string, time: string}, text: string, remaining: Attachment[]) {
            const receipt = {
                id: result.id, time: Number(result.time) || Math.floor(Date.now() / 1000),
                sender: accountId, own: true, text, name: '我',
            }
            edit(key, {attachments: remaining, receipt})
            recent.refresh()
        }
        edit(key, {sending: true, error: ''})
        try {
            // 每个回执只移除对应附件。失败时停止，避免重发之前已确认的消息。
            for (const [index, item] of files.entries()) {
                if (!mounted.current) return
                edit(key, {progress: '发送附件 ' + (index + 1) + ' / ' + files.length})
                const result = await upload(accountId, kind, id, item)
                confirmed(result, '[' + labels[item.type] + ']', files.slice(index + 1))
            }
            if (draft.text.trim() && mounted.current) {
                edit(key, {progress: '发送文字'})
                const result = await request<{id: string, time: string}>('api/chats/send', {
                    kind, id, text: draft.text, reply: draft.reply?.id, mention: draft.mention?.id,
                }, undefined, accountId)
                confirmed(result, draft.text, [])
            }
            edit(key, {text: '', mention: undefined, reply: undefined})
        } catch (error) {
            edit(key, {error: error instanceof RequestError && error.status < 500
                ? '发送请求被拒绝，请检查账号状态、接收方和附件格式' : '暂时无法确认是否发送成功，请先刷新聊天记录，避免重复发送'})
        } finally {
            edit(key, {sending: false, progress: ''})
        }
    }

    return <section className={'chats' + (peer ? ' active' : '')} aria-label="会话">
        <aside className="inbox" ref={inbox} onKeyDown={event => {
            if (!(event.target instanceof HTMLInputElement) || event.nativeEvent.isComposing) return
            if (event.key === 'Enter' && first) select(first)
            if (event.key === 'Escape') setQuery('')
        }}>
            <div className="inbox-controls">
                <div className="spread">
                    <h1>会话</h1>
                    <IconButton className="icon" onPress={refresh} isDisabled={source.busy || waiting}
                            aria-label="刷新会话"><RefreshCw className={source.busy || waiting ? 'spin' : ''}/></IconButton>
                </div>
                <SearchBox label="搜索名称、备注或号码" shortcut value={query} change={text => { setQuery(text); setLimit(50) }}/>
                <div className="switcher">
                    {(Object.keys(tabs) as ChatFilter[]).map(key =>
                        <Button key={key} variant="ghost" aria-pressed={tab === key} onPress={() => {
                            setTab(key)
                            setLimit(50)
                        }}>{tabs[key]}{key !== 'recent' && <small>{{groups, friends}[key].data?.length}</small>}</Button>)}
                </div>
            </div>
            <div className="threads" key={tab + match} role="region" aria-label={tabs[tab] + '列表'}>
                {source.error || waiting || !source.data ? <Loading error={source.error}/> :
                    !filtered.length ? <p className="center">{match ? '没有匹配的会话' : tab === 'recent'
                        ? friends.error || groups.error || '暂无最近会话' : '暂无' + tabs[tab]}</p>
                        : filtered.slice(0, limit).map(key => {
                            const item = peers.get(key)!
                            const group = item.kind === 'groups'
                            const silent = muted.values.includes(key)
                            const last = previews.get(key)
                            const draft = drafts[key]?.text || drafts[key]?.attachments?.[0]?.file.name
                            const prefix = group && last?.sender ? last.sender + '：' : ''
                            const info = group ? item.id + (item.members != null ? ' · ' + item.members + ' 人' : '')
                                : (item.remark && item.name ? item.name + ' · ' : '') + item.id
                            return <button key={key} className="thread" aria-current={selected === key || undefined}
                                           onClick={() => {
                                               select(key)
                                               if (matchMedia('(pointer: fine)').matches) {
                                                   requestAnimationFrame(() => inbox.current?.parentElement?.querySelector<HTMLTextAreaElement>('.write textarea')?.focus())
                                               }
                                           }}>
                                <Avatar id={item.id} name={nameOf(item)} group={group}/>
                                <span>
                                    <span className="row">
                                        {pins.values.includes(key) && <Pin aria-label="已置顶"/>}
                                        {group && <Users aria-label="群聊"/>}
                                        <strong>{nameOf(item)}</strong>
                                        {silent && <BellOff aria-label="本机免打扰"/>}
                                        {!silent && !!last?.unread && <b className="unread">{last.unread > 99 ? '99+' : last.unread}</b>}
                                        {!!last?.time && <time>{previewTime(last.time)}</time>}
                                    </span>
                                    <small>{draft ? <><b>草稿</b> {draft}</> : silent && last?.unread ? '有新消息' : last?.preview ? prefix + last.preview : info}</small>
                                </span>
                            </button>
                        })}
                {filtered.length > limit && <Button variant="ghost" onPress={() => setLimit(limit + 50)}>显示更多</Button>}
            </div>
        </aside>
        {peer ? <ChatWindow active={active} key={keyOf(peer)} peer={peer} accountId={accountId} connected={connected} back={() => select('')}
                            muted={muted.values.includes(keyOf(peer))} mute={() => muted.toggle(keyOf(peer))}
                            directory={directory} pinned={pins.values.includes(keyOf(peer))} pin={() => pins.toggle(keyOf(peer))}
                            draft={drafts[keyOf(peer)] ?? {text: ''}} send={() => send(peer)}
                            change={patch => edit(keyOf(peer), patch)}/>
            : <div className="empty-chat"><MessagesSquare/><h2>选择一个会话</h2></div>}
    </section>
}
