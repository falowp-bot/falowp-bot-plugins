import {Button, Spinner} from '@heroui/react'
import {ArrowDown, ArrowLeft, RefreshCw, Search, SendHorizontal, Ellipsis, AtSign, Smile, X} from 'lucide-react'
import {useContext, useEffect, useLayoutEffect, useRef, useState} from 'react'
import {useSystemTime} from '../../shared/time'
import {IsOwner} from '../../shared/auth/auth'
import {keyOf, nameOf, type Directory, type Peer} from '../../shared/contacts'
import {Avatar} from '../../shared/ui/Avatar'
import {CopyButton} from '../../shared/ui/CopyButton'
import {IconButton} from '../../shared/ui/IconButton'
import {Loading} from '../../shared/ui/Page'
import {EmojiPicker, MessageActions, PeerDetails, summary, type Mention} from './ChatActions'
import {AttachmentPreview, Picker, prepare, validate, type Attachment} from './ChatAttachments'
import {MessageBody} from './ChatMedia'
import {HistoryDialog} from './HistoryDialog'
import {MessageSearch} from './MessageSearch'
import {useHistory, type Message} from './useHistory'
import {useReadReceipt} from './useReadReceipt'

export type Draft = {
    reply?: Message, mention?: Mention, text: string, attachments?: Attachment[], sending?: boolean, progress?: string, error?: string, receipt?: Message
}

type WindowProps = {
    muted: boolean, mute: () => void,
    directory: Directory, pinned: boolean, pin: () => void,
    active: boolean, peer: Peer, accountId: string, connected: boolean, draft: Draft, back: () => void, change: (patch: Partial<Draft>) => void, send: () => void
}

export function ChatWindow({active, peer, accountId, connected, draft, back, change, send, directory, pinned, pin, muted, mute}: WindowProps) {
    const {clock, day} = useSystemTime()
    const {items, error, more, older, olderError, loading, refresh, reset, visibleId} = useHistory(
        accountId, peer.kind, peer.id, active, directory.changes[keyOf(peer)], draft.receipt
    )
    const group = peer.kind === 'groups'
    const view = useRef<HTMLDivElement>(null)
    const input = useRef<HTMLTextAreaElement>(null)
    useLayoutEffect(() => {
        if (!active) view.current?.querySelectorAll<HTMLMediaElement>('audio, video').forEach(player => player.pause())
    }, [active])
    const bottom = useRef(true)
    const anchor = useRef<{node: Element, top: number} | null>(null)
    const owner = useContext(IsOwner)
    const [history, setHistory] = useState<{message?: Message, latest?: string}>()
    const [menu, setMenu] = useState<Message | 'details' | 'mention' | 'emoji'>()
    const [note, setNote] = useState('')
    const recent = directory.recent.data?.find(item => item.kind === peer.kind && item.id === peer.id)
    const readable = active && connected && !error && (recent?.unread || !items?.at(-1)?.own)
    useReadReceipt(view, accountId, peer, readable ? visibleId : undefined, directory.recent.refresh, setNote)
    useEffect(() => {
        if (!note) return
        const timer = setTimeout(() => setNote(''), 2200)
        return () => clearTimeout(timer)
    }, [note])
    function close() {
        setHistory(undefined)
        setMenu(undefined)
    }
    function done(message: string) {
        close()
        setNote(message)
        refresh()
        directory.recent.refresh()
    }
    function compose(patch: Partial<Draft>) {
        if (!draft.sending) change({...patch, error: ''})
        close()
        requestAnimationFrame(() => input.current?.focus())
    }
    const [dragging, setDragging] = useState(false)
    const attachments = draft.attachments ?? []
    function add(files: Attachment[]) {
        if (draft.sending) return
        const next = [...attachments, ...files]
        const error = validate(next)
        change(error ? {error} : {attachments: next, error: ''})
    }
    const [away, setAway] = useState(false)
    const [searching, setSearching] = useState(false)
    const [scrolled, setScrolled] = useState(false)
    useLayoutEffect(() => {
        const el = input.current
        if (!active || !el) return
        el.style.height = 'auto'
        el.style.height = el.scrollHeight + 'px'
    }, [draft.text, active])
    useEffect(() => {
        if (!active) return
        function find(event: KeyboardEvent) {
            if ((event.ctrlKey || event.metaKey) && event.key.toLowerCase() === 'f' && !document.querySelector('dialog[open]')) {
                event.preventDefault()
                setSearching(true)
                view.current?.parentElement?.querySelector<HTMLInputElement>('.message-search input')?.select()
            }
        }
        window.addEventListener('keydown', find)
        return () => window.removeEventListener('keydown', find)
    }, [active])
    const last = items?.at(-1)?.id
    function scrollDown() {
        if (view.current) view.current.scrollTop = view.current.scrollHeight
        bottom.current = true
        setAway(false)
        setScrolled(false)
    }
    // 以原来的第一条消息为锚点，加载历史时保留当前阅读位置
    function loadOlder(until?: number) {
        void older(() => {
            const node = view.current?.querySelector('.message')
            if (node) anchor.current = {node, top: node.getBoundingClientRect().top}
        }, until)
    }
    useLayoutEffect(() => {
        const el = view.current
        if (el && anchor.current) {
            const {node, top} = anchor.current
            el.scrollTop += node.getBoundingClientRect().top - top
            anchor.current = null
        }
    }, [items])
    useLayoutEffect(() => {
        if (bottom.current) scrollDown()
        else setAway(true)
    }, [last])
    useLayoutEffect(() => {
        if (draft.receipt) scrollDown()
    }, [draft.receipt])
    useLayoutEffect(() => {
        if (bottom.current) scrollDown()
    }, [attachments.length])
    useLayoutEffect(() => {
        const el = view.current
        if (!el) return
        const observer = new ResizeObserver(() => {
            if (bottom.current) scrollDown()
        })
        observer.observe(el)
        return () => observer.disconnect()
    }, [])

    return <div className="chat-window" onDragOver={event => {
        if (!event.dataTransfer.types.includes('Files')) return
        event.preventDefault()
        if (!draft.sending) setDragging(true)
    }} onDragLeave={event => {
        if (!event.currentTarget.contains(event.relatedTarget as Node | null)) setDragging(false)
    }} onDrop={event => {
        event.preventDefault()
        setDragging(false)
        if (event.dataTransfer.files.length) add(prepare(event.dataTransfer.files))
    }}>
        {dragging && <div className="drop-zone">松开添加到待发送列表</div>}
        <div className="chat-title row">
            <IconButton className="back icon" aria-label="返回会话列表" onPress={back}><ArrowLeft/></IconButton>
            <Avatar id={peer.id} name={nameOf(peer)} group={group}/>
            <div>
                <h2>{nameOf(peer)}</h2>
                <div className="row">
                    <small>{group ? '群聊' : '私聊'} · {peer.id}{group && peer.members != null && ' · ' + peer.members + ' 人'}</small>
                    <CopyButton text={peer.id}/>
                </div>
            </div>
            <IconButton aria-label="查找消息" aria-pressed={searching}
                    className="icon" onPress={() => setSearching(!searching)}><Search/></IconButton>
            <IconButton aria-label="刷新聊天记录" className="icon" onPress={refresh}><RefreshCw/></IconButton>
            <IconButton aria-label="会话详情" className="icon" onPress={() => setMenu('details')}><Ellipsis/></IconButton>
        </div>
        {history && owner && <HistoryDialog accountId={accountId} peer={peer} {...history} close={close}
            back={() => setHistory(undefined)} done={(text, native) => {
                if (native) {
                    reset()
                    change({receipt: undefined, reply: undefined})
                    setSearching(false)
                    scrollDown()
                }
                done(text)
            }}/>}
        {!history && menu && typeof menu === 'object' && <MessageActions peer={peer} peers={Array.from(directory.peers.values())}
            removeRecord={owner ? () => setHistory({message: menu}) : undefined}
            accountId={accountId} message={menu} close={close} done={done} reply={() => compose({reply: menu})}
            mention={mention => compose({mention})}/>}
        {menu === 'emoji' && <EmojiPicker close={close} insert={emoji => {
            const start = input.current?.selectionStart ?? draft.text.length
            const end = input.current?.selectionEnd ?? draft.text.length
            const text = draft.text.slice(0, start) + emoji + draft.text.slice(end)
            if (text.length <= 2000) {
                compose({text})
                requestAnimationFrame(() => input.current?.setSelectionRange(start + emoji.length, start + emoji.length))
            }
        }}/>}
        {!history && (menu === 'details' || menu === 'mention') && <PeerDetails peer={peer} accountId={accountId}
            manage={owner && !draft.sending ? () => setHistory({latest: visibleId}) : undefined}
            pinned={pinned} toggle={pin} muted={muted} mute={mute} membersOnly={menu === 'mention'} mention={mention => compose({mention})}
            close={close} done={done}/>}
        {searching && <MessageSearch items={items} more={more} loading={loading} earlier={loadOlder} view={view} close={() => setSearching(false)}/>}
        <div ref={view} className="messages" tabIndex={0} role="region" aria-label="聊天记录" onPlayCapture={event => {
            view.current?.querySelectorAll<HTMLMediaElement>('audio, video').forEach(player => {
                if (player !== event.target) player.pause()
            })
        }} onScroll={event => {
            const el = event.currentTarget
            if (!el.clientHeight) return
            const distance = el.scrollHeight - el.scrollTop - el.clientHeight
            bottom.current = distance < 36
            setScrolled(distance > 180)
            if (bottom.current) setAway(false)
        }}>
            {!items ? <Loading error={error}/> : <>
                {more && <Button size="sm" variant="ghost" isDisabled={loading} onPress={() => loadOlder()}>
                    {loading ? '正在加载…' : '查看更早的消息'}
                </Button>}
                {olderError && <p role="alert" className="error">{olderError}</p>}
                {!items.length && <p className="center">暂无聊天记录</p>}
                {items.map((message, index) => <div key={message.id}>
                    {(!index || day(items[index - 1].time) !== day(message.time)) &&
                        <div className="day">{day(message.time)}</div>}
                    <div data-message={message.id} className={'message' + (message.own ? ' own' : '')}>
                        <Avatar id={message.sender} name={message.name || nameOf(peer)}/>
                        <div>
                            <small>{!message.own && group && (message.name || message.sender || '群成员')}
                                <time>{clock(message.time)}</time>
                                <button className="message-actions" aria-label="消息操作" disabled={draft.sending}
                                    onClick={() => setMenu(message)}><Ellipsis/></button>
                            </small>
                            <MessageBody message={message} accountId={accountId} kind={peer.kind} id={peer.id}/>
                        </div>
                    </div>
                </div>)}
            </>}
        </div>
        <div className="composer">
            {note && <span className="sending" role="status">{note}</span>}
            {draft.sending && <span className="sending" role="status"><Spinner size="sm"/>{draft.progress || '发送中'}</span>}
            {(away || scrolled) && <Button className="jump" size="sm" onPress={scrollDown}>
                <ArrowDown/>{away ? '新消息' : '回到最新'}
            </Button>}
            {!connected ? <p className="error" role="alert">连接已断开，重新连接后就能继续发送</p>
                : (draft.error || (items && error)) && <p role="alert" className="error">{draft.error || '消息同步失败，正在重试'}</p>}
            <div className="write">
                {draft.reply && <div className="draft-reference row">
                    <span>回复 {draft.reply.name || draft.reply.sender} · {summary(draft.reply)}</span>
                    <button aria-label="取消回复" disabled={draft.sending} onClick={() => change({reply: undefined})}><X/></button>
                </div>}
                {draft.mention && <div className="draft-reference row"><span>@{draft.mention.name}</span>
                    <button aria-label="取消提及" disabled={draft.sending} onClick={() => change({mention: undefined})}><X/></button>
                </div>}
                {!!attachments.length && <div className="attachments">
                    {attachments.map((item, index) => <AttachmentPreview key={index} item={item} disabled={!!draft.sending}
                        remove={() => change({attachments: attachments.filter((_, i) => i !== index), error: ''})}/>)}
                </div>}
                <textarea ref={input} aria-label="消息内容" placeholder="输入消息，或粘贴图片…" rows={1} maxLength={2000}
                          value={draft.text} readOnly={draft.sending} onChange={event => change({text: event.target.value, error: ''})}
                          onPaste={event => {
                              if (!event.clipboardData.files.length) return
                              event.preventDefault()
                              add(prepare(event.clipboardData.files))
                          }}
                          onKeyDown={event => {
                              if (event.key !== 'Enter' || event.shiftKey || event.nativeEvent.isComposing) return
                              // 部分输入法在确认候选词时先结束组合，再触发键码为 229 的回车
                              //noinspection JSDeprecatedSymbols
                              if (event.keyCode === 229) return
                              event.preventDefault()
                              if (!event.repeat) send()
                          }}/>
                <div className="spread">
                    <div className="row compose-tools">
                        <Picker disabled={!!draft.sending} add={add}/>
                        <IconButton size="sm" className="icon" aria-label="插入表情"
                                isDisabled={!!draft.sending} onPress={() => setMenu('emoji')}><Smile/></IconButton>
                        {group && <IconButton size="sm" className="icon" aria-label="提及成员"
                                isDisabled={!!draft.sending} onPress={() => setMenu('mention')}><AtSign/></IconButton>}
                    </div>
                    <small>{draft.text.length > 1800 ? draft.text.length + ' / 2000' : 'Shift + Enter 换行'}</small>
                    <Button isDisabled={!connected || (!draft.text.trim() && !attachments.length) || draft.sending}
                            onPress={() => { send(); input.current?.focus() }}>
                        {draft.sending ? <Spinner size="sm"/> : <SendHorizontal/>}{draft.error && !draft.sending ? '重试' : '发送'}
                    </Button>
                </div>
            </div>
        </div>
    </div>
}
