import {Button} from '@heroui/react'
import {
    MessageCircle, Smile, AtSign, BellOff, CheckCheck, Copy, Download, Folder, Forward, Pin, Reply, Undo2,
    Users, History, Trash2,
} from 'lucide-react'
import {useEffect, useState} from 'react'
import {useSystemTime} from '../../shared/time'
import {reason, request} from '../../shared/api'
import {nameOf, keyOf, type Peer} from '../../shared/contacts'
import {Avatar} from '../../shared/ui/Avatar'
import {Check} from '../../shared/ui/Controls'
import {Loading} from '../../shared/ui/Page'
import {Dialog} from '../../shared/ui/PanelDialog'
import {SearchBox} from '../../shared/ui/SearchBox'
import {fileSize} from './ChatMedia'
import type {Message} from './useHistory'

export type Mention = {id: string, name: string}
export function summary(message: Message) {
    return message.text || message.parts?.map(part => part.type === 'text' ? part.text : part.name || '[附件]').join('') || '[消息]'
}

type Location = {accountId: string, peer: Peer}
function perform({accountId, peer}: Location, params: object) {
    return request('api/chats/action', {kind: peer.kind, id: peer.id, ...params}, undefined, accountId)
}

const emojis = Array.from('😀😁😂😅😊😍🥰😎🤔😴😭😱😡😇🤣🙃😋😉😏🥹🤗😘😆🤩🥳🫡👍👏🤝👌🙏💪👋❤️🎉🌹🔥✨💯🐱🐶🍉☕🎂'.replaceAll('️', ''))

export function EmojiPicker({insert, close}: {insert: (emoji: string) => void, close: () => void}) {
    return <Dialog icon={Smile} title="插入表情" close={close}>
        <div className="emoji-grid">{emojis.map(emoji => <button key={emoji} onClick={() => insert(emoji)}>{emoji}</button>)}</div>
    </Dialog>
}

type MessageProps = Location & {
    peers: Peer[], message: Message, close: () => void, done: (text: string) => void,
    removeRecord?: () => void, reply: () => void, mention: (member: Mention) => void
}

export function MessageActions({message, peers, close, done, reply, mention, removeRecord, ...location}: MessageProps) {
    const [action, choose] = useState<'recall' | 'forward'>()
    const [destination, setDestination] = useState<Peer>()
    const [query, setQuery] = useState('')
    const [remove, setRemove] = useState(false)
    const [busy, setBusy] = useState(false)
    const [error, setError] = useState('')
    const text = summary(message)
    async function send(action: string, extra: object, note: string) {
        if (busy) return
        setBusy(true)
        setError('')
        try {
            await perform(location, {action, message: message.id, ...extra})
            done(note)
        } catch (cause) {
            setError(reason(cause))
        } finally {
            setBusy(false)
        }
    }
    const title = action === 'recall' ? '确认撤回这条消息？' : action === 'forward' ? '转发消息' : '消息操作'
    return <Dialog icon={MessageCircle} title={title} busy={busy} close={close}>
        <div className="chat-actions">
            <p className="action-preview">{text.slice(0, 250)}</p>
            {!action && <>
                <div className="action-grid">
                    <Button variant="ghost" isDisabled={busy} onPress={reply}><Reply/>引用回复</Button>
                    <Button variant="ghost" isDisabled={busy} onPress={async () => {
                        try { await navigator.clipboard.writeText(text); done('已复制') }
                        catch { setError('复制失败，请选中消息文字手动复制') }
                    }}><Copy/>复制文字</Button>
                    <Button variant="ghost" isDisabled={busy} onPress={() => choose('forward')}><Forward/>转发</Button>
                    {message.own ? <Button variant="ghost" isDisabled={busy} onPress={() => choose('recall')}><Undo2/>撤回</Button>
                        : location.peer.kind === 'groups' && /^[1-9]\d*$/.test(message.sender) &&
                            <Button variant="ghost" isDisabled={busy} onPress={() => mention({id: message.sender, name: message.name || message.sender})}>
                                <AtSign/>提及对方
                            </Button>}
                    {removeRecord && <Button variant="ghost" isDisabled={busy} onPress={removeRecord}>
                        <Trash2/>删除记录</Button>}
                </div>
                <div className="spread"><small>表情回应</small><Check checked={remove} change={setRemove}>取消已有回应</Check></div>
                <div className="emoji-grid">{Array.from('👍😂👏🌹🎉🤝').map(emoji =>
                    <button key={emoji} disabled={busy} onClick={() => send('reaction',
                        {emoji: String(emoji.codePointAt(0)), set: !remove}, remove ? '已取消回应' : '已发送回应')}>{emoji}</button>)}</div>
            </>}
            {action === 'forward' && (destination ? <div className="row">
                <Avatar id={destination.id} name={nameOf(destination)} group={destination.kind === 'groups'}/>
                <div><strong>{nameOf(destination)}</strong>
                    <small>{destination.kind === 'groups' ? '群聊' : '私聊'} · {destination.id}</small></div>
            </div> : <>
                <SearchBox value={query} label="搜索转发对象" change={setQuery}/>
                <div className="peer-options">{peers.filter(peer =>
                    [peer.id, peer.name, peer.remark].join(' ').toLowerCase().includes(query.toLowerCase().trim())
                ).slice(0, 80).map(peer => <button className="row" key={keyOf(peer)} onClick={() => setDestination(peer)}>
                    <Avatar id={peer.id} name={nameOf(peer)} group={peer.kind === 'groups'}/>
                    <div><strong>{nameOf(peer)}</strong><small>{peer.kind === 'groups' ? '群聊' : '私聊'} · {peer.id}</small></div>
                </button>)}</div>
            </>)}
            {error && <p role="alert" className="error">{error}</p>}
            {action && <div className="actions">
                <Button variant="ghost" isDisabled={busy} onPress={() => {
                    if (destination) setDestination(undefined)
                    else choose(undefined)
                    setError('')
                }}>返回</Button>
                {destination && <Button isDisabled={busy} onPress={() => send('forward',
                    {to: {kind: destination.kind, id: destination.id}}, '已转发给 ' + nameOf(destination))}>确认转发</Button>}
                {action === 'recall' && <Button variant="danger" isDisabled={busy}
                    onPress={() => send('recall', {}, '已撤回')}>确认撤回</Button>}
            </div>}
        </div>
    </Dialog>
}

type GroupPage = {
    files: {id: string, name: string, size: number}[], folders: {id: string, name: string}[],
    nextIndex: number, complete: boolean
}
type GroupData = {
    members?: (Mention & {role: string})[], notices?: {sender: string, text: string, time: number}[], files?: GroupPage
}
const tabs = {members: '群成员', notices: '群公告', files: '群文件'}
type Section = keyof GroupData

export function PeerDetails({close, done, pinned, toggle, muted, mute, mention, membersOnly, manage, ...location}: Location & {
    close: () => void, done: (note: string) => void, pinned: boolean, toggle: () => void,
    muted: boolean, mute: () => void, manage?: () => void,
    mention: (member: Mention) => void, membersOnly: boolean
}) {
    const {dateTime} = useSystemTime()
    const {accountId, peer} = location
    const {kind, id} = peer
    const group = kind === 'groups'
    const [section, setSection] = useState<Section | undefined>(membersOnly ? 'members' : undefined)
    const [data, setData] = useState<GroupData>()
    const [query, setQuery] = useState('')
    const [stack, setStack] = useState([{id: '', name: '根目录', start: 0}])
    const folder = stack[stack.length - 1]
    const [error, setError] = useState('')
    const [busy, setBusy] = useState(false)
    useEffect(() => {
        if (!section) return
        const controller = new AbortController()
        setError('')
        setData(undefined)
        request('api/chats/group', {kind, id, section, folder: folder.id, start: folder.start}, controller.signal, accountId)
            .then(value => { if (!controller.signal.aborted) setData({[section]: value}) })
            .catch(cause => { if (!controller.signal.aborted) setError(reason(cause)) })
        return () => controller.abort()
    }, [accountId, kind, id, section, folder])
    async function action(file?: string) {
        if (busy) return
        setBusy(true)
        setError('')
        try {
            if (!file) {
                await perform(location, {action: 'read'})
                done('已标为已读')
            } else {
                const {url} = await request<{url: string}>('api/chats/group', {kind, id, section: 'download', file}, undefined, accountId)
                const target = new URL(url)
                if (target.protocol !== 'https:' || target.username || target.password) {
                    return setError('群文件下载地址无效，请刷新文件列表后重试')
                }
                const link = document.createElement('a')
                link.href = target.href
                link.target = '_blank'
                link.rel = 'noopener noreferrer'
                link.click()
            }
        } catch (cause) {
            setError(reason(cause))
        } finally {
            setBusy(false)
        }
    }
    const members = data?.members?.filter(item => (item.id + item.name).toLowerCase().includes(query.trim().toLowerCase()))
    const files = data?.files
    return <Dialog icon={Users} title={membersOnly ? '选择要提及的成员' : nameOf(peer)} close={close}>
        <div className="chat-actions">
            {!membersOnly && <>
                <small>{group ? '群聊' : '私聊'} · {id}{peer.members != null && ' · ' + peer.members + ' 人'}</small>
                <div className="action-grid">
                    <Button variant="outline" onPress={toggle}><Pin/>{pinned ? '取消置顶' : '本机置顶'}</Button>
                    <Button variant="outline" onPress={mute}><BellOff/>{muted ? '取消免打扰' : '本机免打扰'}</Button>
                    <Button variant="outline" isDisabled={busy} onPress={() => action()}><CheckCheck/>标为已读</Button>
                    {manage && <Button variant="outline" isDisabled={busy} onPress={manage}><History/>管理聊天记录</Button>}
                </div>
                {group && <div className="switcher">{(Object.keys(tabs) as Section[]).map(key =>
                    <Button key={key} variant="ghost" aria-pressed={section === key} onPress={() => setSection(key)}>{tabs[key]}</Button>)}</div>}
            </>}
            {error && <p role="alert" className="error">{error}</p>}
            {section && !data && !error && <Loading error=""/>}
            {members && <>
                <SearchBox label="搜索群成员或 QQ 号" value={query} change={setQuery}/>
                <div className="peer-options">
                    {members.slice(0, 100).map(member => <button className="row" key={member.id} onClick={() => mention(member)}>
                        <Avatar id={member.id} name={member.name}/><div><strong>{member.name}</strong><small>{member.id}</small></div>
                        {['owner', 'admin'].includes(member.role) && <Users/>}<AtSign/>
                    </button>)}
                    {!members.length && <small>没有匹配的成员</small>}
                    {members.length > 100 && <small>这里只显示前 100 位成员，可输入昵称或 QQ 号查找其他人</small>}
                </div>
            </>}
            {data?.notices && <div className="peer-options">
                {data.notices.map((item, index) => <article key={index}>
                    <small>{item.sender} · {dateTime(item.time * 1000)}</small>
                    <p>{item.text || '[图片公告]'}</p>
                </article>)}
                {!data.notices.length && <small>暂无群公告</small>}
            </div>}
            {files && <>
                <div className="spread"><strong>{folder.name}</strong>{stack.length > 1 &&
                    <Button variant="ghost" size="sm" onPress={() => setStack(stack.slice(0, -1))}>返回</Button>}</div>
                <div className="peer-options">
                    {files.folders.map(item => <button key={item.id} className="row" onClick={() => setStack([...stack, {...item, start: 0}])}>
                        <Folder/><strong>{item.name}</strong></button>)}
                    {files.files.map(item => <button key={item.id} className="row" disabled={busy} onClick={() => action(item.id)}>
                        <div><strong>{item.name}</strong><small>{fileSize(item.size)}</small></div><Download/></button>)}
                    {!files.files.length && !files.folders.length && <small>暂无文件</small>}
                </div>
                {!files.complete && files.nextIndex > folder.start &&
                    <Button variant="ghost" onPress={() => setStack([...stack, {...folder, start: files.nextIndex}])}>下一页</Button>}
            </>}
        </div>
    </Dialog>
}
