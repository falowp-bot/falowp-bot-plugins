import {Button, Spinner, Tooltip} from '@heroui/react'
import {ArrowRight, ChevronRight, CircleAlert, Clock3, Expand, MessageCircle, ScanLine, ShieldCheck} from 'lucide-react'
import {useState} from 'react'
import {useSystemTime} from '../../shared/time'
import spring from '../../assets/spring.webp'
import {keyOf, nameOf, type Directory} from '../../shared/contacts'
import {phases, type Session} from '../../shared/session'
import {Avatar} from '../../shared/ui/Avatar'
import {CopyButton} from '../../shared/ui/CopyButton'
import {Loading} from '../../shared/ui/Page'
import {Dialog} from '../../shared/ui/PanelDialog'
import {Tip} from '../../shared/ui/Tip'
import {ProfileTools} from './ProfileTools'
import {System} from './System'
import './overview.css'

type Open = (peer?: string) => void

function Scan({qr}: {qr: string}) {
    const [zoom, setZoom] = useState(false)
    const code = <img src={'data:image/png;base64,' + qr} alt="QQ 登录二维码"/>
    return <div className="scan">
        <button type="button" className="code" onClick={() => setZoom(true)} aria-label="放大登录二维码">{code}</button>
        <Button variant="ghost" onPress={() => setZoom(true)} size="sm"><Expand/>放大二维码</Button>
        {zoom && <Dialog icon={ScanLine} title="使用手机 QQ 扫码" close={() => setZoom(false)}>
            <div className="code large">{code}</div>
            <p>在手机上确认登录。请勿分享或转发此二维码。</p>
        </Dialog>}
    </div>
}

function OnlineTime({seconds, since}: {seconds: number, since: number}) {
    const {dateTime} = useSystemTime()
    const days = Math.floor(seconds / 86400)
    const hours = Math.floor(seconds / 3600) % 24
    const minutes = Math.floor(seconds / 60) % 60
    return <Tip text={`本次连续在线始于 ${dateTime(since)}`}><Tooltip.Trigger role="note" className="online-time">
        <Clock3/>已连续在线
        {days > 0 && <><b>{days}</b>天</>}
        {seconds >= 3600 && <><b>{hours}</b>小时</>}
        {seconds >= 60 ? <><b>{minutes}</b>分钟</> : <><b>{seconds}</b>秒</>}
    </Tooltip.Trigger></Tip>
}

function Pairing({data}: {data: Session}) {
    if (data.restricted) return <section className="pair">
        <div>
            <span className="pill warning"><CircleAlert/>账号受限</span>
            <h2>QQ 业务请求已暂停</h2>
            <p>请在 QQ 官方客户端完成身份验证，确认限制解除后，在「设置」的「请求诊断」中恢复请求。</p>
        </div>
        <ShieldCheck className="failed"/>
    </section>
    const failed = data.phase === 'ERROR' || data.phase === 'RETRYING' || data.phase === 'KICKED'
    return <section className="pair">
        <div>
            <span className={'pill ' + (failed ? 'warning' : '')}>
                {failed ? <CircleAlert/> : <ScanLine/>}{phases[data.phase]}
            </span>
            {data.phase === 'SCAN' ? <>
                <h2>扫码登录 QQ</h2>
                <p role="status">{data.message}</p>
                <ol className="steps">
                    <li>打开手机 QQ，点击右上角的「+」</li>
                    <li>选择「扫一扫」，扫描登录二维码</li>
                    <li>在手机上确认登录</li>
                </ol>
                <p className="hint"><ShieldCheck/>二维码过期后自动更新，请勿转发</p>
            </> : <>
                <h2>{data.phase === 'KICKED' ? 'QQ 已下线' : failed ? '暂时无法连接 QQ' : '正在连接 QQ'}</h2>
                <p role="status">{data.message}</p>
            </>}
        </div>
        {data.phase === 'SCAN' && data.qr ? <Scan key={data.qr} qr={data.qr}/>
            : failed ? <CircleAlert className="failed"/> : <Spinner size="lg" aria-label="连接中"/>}
    </section>
}

function Recents({directory, open}: {directory: Directory, open: Open}) {
    const {previewTime} = useSystemTime()
    const {peers, recent, friends, groups} = directory
    const items = recent.data?.filter(item => peers.has(keyOf(item))).sort((a, b) => b.time - a.time)
    const error = recent.error || friends.error || groups.error
    return <section className="panel recents">
        <div className="panel-title spread">
            <h2><MessageCircle/>最近会话</h2>
            <Button variant="ghost" size="sm" onPress={() => open('')}>进入会话<ArrowRight/></Button>
        </div>
        {!items || friends.busy || groups.busy ? <Loading error={error}/> : !items.length
            ? <p className="center">{error || '暂无最近会话'}</p>
            : <div className="recent-list">
                {items.slice(0, 12).map(item => {
                    const key = keyOf(item)
                    const peer = peers.get(key)!
                    return <button className="row" key={key} onClick={() => open(key)}>
                        <Avatar id={item.id} name={nameOf(peer)} group={item.kind === 'groups'}/>
                        <strong>{nameOf(peer)}</strong>
                        {item.kind === 'groups' && <span className="tag">群聊</span>}
                        <time>{previewTime(item.time)}</time>
                        <ChevronRight/>
                    </button>
                })}
            </div>}
    </section>
}

export function Overview({data, directory, connected, open}: {
    data: Session, directory: Directory, connected: boolean, open: Open
}) {
    const {nickname, onlineSeconds, onlineSince} = data
    const accountId = data.accountId!
    return <>
        <section className="account-banner">
            <img className="scenery" src={spring} alt=""/>
            <div className="identity">
                <Avatar id={accountId} name={nickname || 'QQ'}/>
                <div>
                    <div className="row">
                        <h1>{nickname || 'QQ 已连接'}</h1>
                        {connected ? <span className="pill good">在线</span> : <span className="pill warning">正在重连</span>}
                    </div>
                    <div className="row number">QQ {accountId}<CopyButton text={accountId}/></div>
                    {connected && onlineSeconds != null && onlineSince != null && <OnlineTime seconds={onlineSeconds} since={onlineSince}/>}
                </div>
            </div>
            {connected && <ProfileTools accountId={accountId}/>}
        </section>
        <System accountId={accountId} refreshContacts={directory.refresh}><Recents directory={directory} open={open}/></System>
    </>
}

export function Offline({data, error}: {data?: Session, error: string}) {
    return <>
        {data && !error ? <Pairing data={data}/> : <Loading error={error}/>}
        <System/>
    </>
}
