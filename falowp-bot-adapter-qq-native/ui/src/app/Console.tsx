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
                                        {canChat && <p>{session?.restricted ? 'QQ 账号受限，请联系所有者完成身份验证。' : 'QQ 尚未连接，请联系所有者登录 QQ。'}</p>}
                                        <System/>
                                    </>}
                                </main>}
                        </div>
                    </Suspense>
                </IsOwner.Provider>
            </Verification.Provider>
        </ZoneOffset.Provider>
        {prompt === 'help' && <Dialog title="使用帮助" close={() => setPrompt(undefined)}>
            {access.role === 'OWNER' && <p>打开手机 QQ 的「扫一扫」，扫描管理台中的二维码并在手机上确认。二维码过期后会自动更新，请勿转发。</p>}
            {canChat && <><p>连续在线从 QQ 核心确认上线开始计算，每满 24 小时记一天。同一账号升级、正常重启或重新扫码后延续原记录。只有消息连接中断、被强制下线或 NTQQ 异常退出才会重新计时。5 分钟内再次被强制下线时，需扫码恢复登录。</p>
            <p>会话中可查看好友和群聊的最近记录。文字和附件会以当前 QQ 账号发出，草稿只保留在当前页面，刷新、退出或 QQ 下线后清空。</p>
            <p>支持粘贴截图、拖放或选择文件。每次最多 9 个附件，按顺序发送，最后发送文字。图片支持 PNG、JPEG、GIF、BMP，单张最大 20 MB。语音支持 WAV、OGG、WebM 和 AMR，最大 10 MB。MP4 视频及普通文件最大 100 MB。</p></>}
            <p>概览中的适配器状态表示框架注册情况，QQ 在线状态显示在账号名称旁。活动任务只统计采样时的任务和协程，定时任务单独展示调度器中已注册的计划。</p>
            {canInvoke && <p>能力调用受登录权限和服务端配置共同限制。写操作需要再次验证身份。可在 <code>bot.adapter.qqNative.ui.capabilities</code> 中列出允许的完整 ID，空列表禁止调用。</p>}
        </Dialog>}
        {prompt === 'logout' && <Dialog icon={LogOut} title="退出管理台？" close={() => setPrompt(undefined)}>
            <p>退出后需要重新登录管理台，已连接的 QQ 账号会保持在线。</p>
            {error && <p role="alert" className="error">{error}</p>}
            <div className="actions">
                <Button variant="ghost" onPress={() => setPrompt(undefined)}>取消</Button>
                <Button onPress={logout}>退出管理台</Button>
            </div>
        </Dialog>}
    </div>
}
