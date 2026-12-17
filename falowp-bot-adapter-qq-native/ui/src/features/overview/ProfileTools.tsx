import {Button} from '@heroui/react'
import {
    ImagePlus, MessagesSquare, PenLine, RefreshCw, Settings2, Signal, SquarePen, UserRound, UserRoundPlus,
} from 'lucide-react'
import {useContext, useEffect, useState} from 'react'
import {useSystemTime} from '../../shared/time'
import {reason, request, useResource} from '../../shared/api'
import {IsOwner} from '../../shared/auth/auth'
import {Loading} from '../../shared/ui/Page'
import {CloseMenu, EmptyMenu, PanelDialog, MenuGroup, MenuNote, MenuRow} from '../../shared/ui/PanelDialog'
import {ActionDialog, type Action} from './ActionDialog'

const profile = [
    {id: 'qqnative.setOnlineStatus', title: '在线状态', icon: Signal, tone: 'green'},
    {id: 'qqnative.setSelfLongNick', title: '个性签名', icon: PenLine, tone: 'blue'},
    {id: 'qqnative.setQQAvatar', title: '更换头像', icon: ImagePlus, tone: 'violet'},
] as const
const space = [
    {id: 'qqnative.getQzonePosts', title: '我的说说', icon: MessagesSquare, tone: 'orange'},
    {id: 'qqnative.publishQzonePost', title: '发表说说', icon: SquarePen, tone: 'blue'},
] as const

export function ProfileTools({accountId}: {accountId: string}) {
    const owner = useContext(IsOwner)
    const [open, setOpen] = useState(false)
    const [selected, select] = useState<Action>()
    const [requests, showRequests] = useState(false)
    const [note, setNote] = useState('')
    if (!owner) return null
    function dismiss() {
        setOpen(false)
        select(undefined)
        showRequests(false)
        setNote('')
    }
    function back() {
        select(undefined)
        showRequests(false)
    }
    function row(item: (typeof profile | typeof space)[number]) {
        return <MenuRow key={item.id} {...item} open={() => { setNote(''); select(item) }}/>
    }
    return <CloseMenu.Provider value={dismiss}>
        <Button variant="outline" className="profile-tools" aria-label="账号管理" size="sm" onPress={() => setOpen(true)}>
            <Settings2/><span>账号管理</span>
        </Button>
        {open && !selected && !requests && <PanelDialog title="账号管理" icon={UserRound} caption={'QQ ' + accountId} close={dismiss}>
            <MenuNote>{note}</MenuNote>
            <MenuGroup title="个人资料">{profile.map(row)}</MenuGroup>
            <MenuGroup title="社交与空间">
                <MenuRow title="好友与加群申请" icon={UserRoundPlus} tone="green" open={() => { setNote(''); showRequests(true) }}/>
                {space.map(row)}
            </MenuGroup>
        </PanelDialog>}
        {requests && <Requests accountId={accountId} close={back}/>}
        {selected?.id === 'qqnative.getQzonePosts' ? <Posts accountId={accountId} close={back}/>
            : selected && <ActionDialog action={selected} accountId={accountId} close={back}
                done={() => { setNote((selected.id === 'qqnative.publishQzonePost' ? '说说已发表' : selected.id === 'qqnative.setQQAvatar' ? '头像已更新' : selected.title + '已更新')); back() }}/>}
    </CloseMenu.Provider>
}

type PendingRequest = {
    flag: string, actor: string, name?: string, comment?: string, invite?: boolean, group?: string, groupName?: string
}

function Requests({accountId, close}: {accountId: string, close: () => void}) {
    const [groups, setGroups] = useState(false)
    const [decision, setDecision] = useState<Action>()
    const [note, setNote] = useState('')
    const resource = useResource<PendingRequest[]>('api/requests/' + (groups ? 'groups' : 'friends'), undefined, accountId)
    const {data, busy, error, refresh} = resource
    function describe(item: PendingRequest) {
        const person = item.name ? item.name + '（' + item.actor + '）' : item.actor
        if (!groups) return person + ' 申请添加你为好友'
        const group = item.groupName ? item.groupName + '（' + item.group + '）' : item.group
        return person + (item.invite ? ' 邀请你加入 ' : ' 申请加入 ') + group
    }
    function decide(item: PendingRequest, approve: boolean) {
        setDecision({
            id: groups ? 'qqnative.setGroupAddRequest' : 'qqnative.setFriendAddRequest',
            title: (approve ? '同意' : '拒绝') + (item.invite ? '邀请' : '申请'),
            input: {flag: item.flag, approve}, detail: describe(item), danger: !approve,
        })
    }
    if (decision) return <ActionDialog action={decision} accountId={accountId} close={() => setDecision(undefined)} done={() => {
        setNote('已' + decision.title)
        setDecision(undefined)
        refresh()
    }}/>
    return <PanelDialog title="好友与加群申请" caption={'QQ ' + accountId} icon={UserRoundPlus} close={close} back={close}>
        <div className="spread"><div className="switcher">
            {['好友申请', '群通知'].map((label, index) => <Button key={label} size="sm" variant="ghost" aria-pressed={groups === !!index}
                onPress={() => { setGroups(!!index); setNote('') }}>{label}</Button>)}
        </div>
            <Button size="sm" variant="ghost" isDisabled={busy} onPress={refresh}><RefreshCw/>刷新</Button>
        </div>
        <MenuNote>{note}</MenuNote>
        {busy || !data ? <Loading error={error}/> : !data.length ? <EmptyMenu icon={UserRoundPlus} title="暂无待处理的申请"/> :
            <div className="menu-feed">{data.map(item => <article key={item.flag + '/' + item.actor}>
                <strong>{describe(item)}</strong>
                {item.comment && <p>{item.comment}</p>}
                <div className="row">
                    <Button size="sm" variant="outline" onPress={() => decide(item, false)}>拒绝</Button>
                    <Button size="sm" onPress={() => decide(item, true)}>同意</Button>
                </div>
            </article>)}</div>}
    </PanelDialog>
}

type FeedPage = {feeds: {content?: string, time?: number, media?: unknown[]}[], nextCursor?: string}

function Posts({accountId, close}: {accountId: string, close: () => void}) {
    const {dateTime} = useSystemTime()
    const [pages, setPages] = useState<FeedPage[]>([])
    const [cursor, setCursor] = useState<string>()
    const [busy, setBusy] = useState(true)
    const [error, setError] = useState('')
    useEffect(() => {
        const controller = new AbortController()
        setBusy(true)
        setError('')
        request<FeedPage>('api/invoke', {id: 'qqnative.getQzonePosts', accountId, input: {nextCursor: cursor}}, controller.signal)
            .then(page => { if (!controller.signal.aborted) setPages(previous => [...previous, page]) })
            .catch(cause => { if (!controller.signal.aborted) setError(reason(cause)) })
            .finally(() => { if (!controller.signal.aborted) setBusy(false) })
        return () => controller.abort()
    }, [accountId, cursor])
    const items = pages.flatMap(page => page.feeds)
    const next = pages.at(-1)?.nextCursor
    return <PanelDialog title="我的说说" caption={'QQ ' + accountId} icon={MessagesSquare} close={close} back={close}>
        <div className="menu-feed">{items.map((post, index) => <article key={index}>
            {post.time && <small>{dateTime(post.time * 1000)}</small>}
            <p>{post.content || '[动态]'}</p>
            {!!post.media?.length && <small>含 {post.media.length} 个媒体附件</small>}
        </article>)}</div>
        {error ? <p role="alert" className="error">{error}</p> : busy ? <Loading error=""/> : !items.length ? <EmptyMenu icon={MessagesSquare} title="暂无说说"/> :
            next && next !== cursor && <Button variant="ghost" onPress={() => setCursor(next)}>加载更多</Button>}
    </PanelDialog>
}
