import {Button} from '@heroui/react'
import {Blocks, CircleHelp, LayoutDashboard, Settings, LogOut, MessageCircle} from 'lucide-react'
import {lazy, Suspense, useEffect, useState} from 'react'
import {Offline, Overview} from '../features/overview/Overview'
import {System} from '../features/overview/System'
import {reason, request, useResource} from '../shared/api'
import {Verification, IsOwner, type Access} from '../shared/auth/auth'
import {useDirectory} from '../shared/contacts'
import {ZoneOffset} from '../shared/time'
import type {Session} from '../shared/session'
import {Brand, ThemeButton} from '../shared/ui/Brand'
import {IconButton} from '../shared/ui/IconButton'
import {Loading} from '../shared/ui/Page'
import {Dialog} from '../shared/ui/PanelDialog'
import './layout.css'

const Capabilities = lazy(() => import('../features/capabilities/Capabilities').then(module => ({default: module.Capabilities})))
const Chats = lazy(() => import('../features/chats/Chats').then(module => ({default: module.Chats})))
const SecuritySettings = lazy(() => import('../features/settings/SecuritySettings').then(module => ({default: module.SecuritySettings})))

const pages = [
    {id: 'overview', name: '概览', icon: LayoutDashboard},
    {id: 'chats', name: '会话', icon: MessageCircle},
    {id: 'capabilities', name: '能力调用', icon: Blocks},
    {id: 'settings', name: '设置', icon: Settings},
] as const

type Page = typeof pages[number]['id']

function OnlineWorkspace({session, connected, accountId, changes, page, navigate}: {
    changes: Record<string, string>,
    session: Session, connected: boolean, accountId: string, page: Page, navigate: (page: Page) => void
}) {
    const directory = useDirectory(accountId, changes)
    const [target, setTarget] = useState<string>()
    const [visited, setVisited] = useState(page === 'chats')
    useEffect(() => {
        if (page === 'chats') setVisited(true)
        else setTarget(undefined)
    }, [page])
    return <>
        {page === 'overview' && <main className="overview">
            <Overview data={session} connected={connected} directory={directory} open={key => {
                setTarget(key)
                navigate('chats')
            }}/>
        </main>}
        {page === 'capabilities' && <main className="capabilities">
            <Capabilities accountId={accountId} directory={directory}/>
        </main>}
        {(visited || page === 'chats') && <main className="chat-page" hidden={page !== 'chats'}>
            <Chats connected={connected} accountId={accountId} directory={directory} target={target} active={page === 'chats'}/>
        </main>}
    </>
}

export function Console({onLogout}: {onLogout: () => void}) {
    const [page, navigate] = useState<Page>('overview')
    const [prompt, setPrompt] = useState<'help' | 'logout'>()
    const [error, setError] = useState('')
    const status = useResource<{
        access: Access, zoneOffsetSeconds: number, botName: string, session?: Session, verified: boolean, changes: Record<string, string>
    }>('status', 2000, undefined, true)
    const idle = status.data?.access.idle
    useEffect(() => {
        if (!idle) return
        let last = 0
        function activity(event: Event) {
            if (!event.isTrusted || document.hidden || Date.now() - last < 15000) return
            last = Date.now()
            void request('api/activity', {}).catch(() => {})
        }
        const events = ['keydown', 'pointerdown', 'wheel', 'touchstart']
        events.forEach(name => window.addEventListener(name, activity, {passive: true}))
        return () => events.forEach(name => window.removeEventListener(name, activity))
    }, [idle])
    if (!status.data) return <Loading error={status.error}/>
    const {access, session} = status.data
    const accountId = session?.phase === 'ONLINE' ? session.accountId : undefined
    const canChat = access.role !== 'VIEWER'
    const canInvoke = access.role === 'ADMIN' || access.role === 'OWNER'
    const available = pages.filter(({id}) => (id !== 'chats' || canChat) && (id !== 'capabilities' || canInvoke))
    const active = available.some(item => item.id === page) ? page : 'overview'
    async function logout() {
        try {
            await request('api/logout', {})
            onLogout()
        } catch (cause) {
            setError(reason(cause))
        }
    }
    return <div className="console">
        <header className="topbar">
            <Brand name={status.data.botName}/>
            <nav aria-label="管理台">
                {available.map(({id, name, icon: Icon}) =>
                    <Button key={name} variant="ghost" aria-current={active === id ? 'page' : undefined}
                            onPress={() => navigate(id)}><Icon/>{name}</Button>)}
            </nav>
            <div className="row utilities">
                <IconButton className="icon" aria-label="使用帮助"
                        onPress={() => setPrompt('help')}><CircleHelp/></IconButton>
                <ThemeButton/>
                <Button variant="ghost" className="logout" onPress={() => setPrompt('logout')} aria-label="退出管理台">
                    <LogOut/><span>退出</span>
                </Button>
            </div>
        </header>
        <ZoneOffset.Provider value={status.data.zoneOffsetSeconds}>
            <Verification.Provider value={{verified: status.data.verified, refresh: status.refresh}}>
                <IsOwner.Provider value={access.role === 'OWNER'}>
                    <Suspense fallback={<Loading error=""/>}>
                        <div className="workspace">
                            {active === 'settings' && <SecuritySettings key={access.expiresAt} accountId={accountId} access={access} logout={() => setPrompt('logout')}/>}
                            {accountId && session && !session.restricted && canChat
                                ? <OnlineWorkspace key={accountId + access.expiresAt} session={session} accountId={accountId}
                                                   changes={status.data.changes} connected={!status.error} page={active} navigate={navigate}/>
                                : active === 'capabilities' ? <main className="capabilities"><Capabilities/></main>
                                : active !== 'settings' && <main className="overview">
                                    {access.role === 'OWNER' ? <Offline data={session} error={status.error}/> : <>
                                        {canChat && <p>{session?.restricted ? 'QQ 账号受限，请联系所有者完成身份验证' : 'QQ 尚未连接，请联系管理台所有者登录'}</p>}
                                        <System/>
                                    </>}
                                </main>}
                        </div>
                    </Suspense>
                </IsOwner.Provider>
            </Verification.Provider>
        </ZoneOffset.Provider>
        {prompt === 'help' && <Dialog title="使用帮助" close={() => setPrompt(undefined)}>
            {access.role === 'OWNER' && <p><strong>登录 QQ</strong><br/>用手机 QQ 的「扫一扫」扫描二维码，再在手机上确认。二维码过期会自动刷新，请勿转发</p>}
            {canChat && <>
                <p><strong>连续在线</strong><br/>从 QQ 核心确认上线起，每满 24 小时计一天。同一账号升级、正常重启或重新扫码会延续原记录</p>
                <p>消息连接中断、被强制下线或 NTQQ 异常退出会重新计时。5 分钟内再次被强制下线，需要扫码恢复登录</p>
                <p><strong>会话与草稿</strong><br/>在「会话」中查看最近的私聊和群聊，消息由当前 QQ 账号发出。刷新页面、退出管理台或 QQ 下线都会清空草稿</p>
                <p><strong>发送附件</strong><br/>可以粘贴截图、拖放或选择文件。每次最多 9 个附件，按顺序发完后再发送文字</p>
                <p>图片（PNG、JPEG、GIF、BMP）每张最多 20 MB<br/>
                    语音（WAV、OGG、WebM、AMR）每条最多 10 MB<br/>
                    MP4 视频和普通文件每个最多 100 MB</p>
            </>}
            <p><strong>运行状态</strong><br/>账号名旁显示 QQ 是否在线，适配器状态表示是否已在框架中注册。活动任务显示采样时的任务和协程，定时任务列出已注册的计划</p>
            {canInvoke && <p><strong>能力调用</strong><br/>可用能力由账号权限和服务端配置共同决定，写操作需要验证身份。可在 <code>bot.adapter.qqNative.ui.capabilities</code> 中填写允许调用的完整 ID，空列表会禁用全部调用</p>}
        </Dialog>}
        {prompt === 'logout' && <Dialog icon={LogOut} title="退出管理台？" close={() => setPrompt(undefined)}>
            <p>退出后 QQ 会保持在线，下次打开管理台需要重新登录</p>
            {error && <p role="alert" className="error">{error}</p>}
            <div className="actions">
                <Button variant="ghost" onPress={() => setPrompt(undefined)}>取消</Button>
                <Button onPress={logout}>退出管理台</Button>
            </div>
        </Dialog>}
    </div>
}
