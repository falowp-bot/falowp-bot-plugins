import {Button} from '@heroui/react'
import {ArrowUpCircle, CheckCircle2, CircleHelp, CloudOff, ExternalLink, Layers, RefreshCw} from 'lucide-react'
import {useEffect, useState} from 'react'
import {useSystemTime} from '../../shared/time'
import {request} from '../../shared/api'
import {Dialog} from '../../shared/ui/PanelDialog'

const statuses = {
    CURRENT: {title: '已是最新', icon: CheckCircle2},
    UPDATE_AVAILABLE: {title: '有更新', icon: ArrowUpCircle},
    AHEAD: {title: '本地版本较新', icon: Layers},
    UNKNOWN: {title: '版本未知', icon: CircleHelp},
    UNAVAILABLE: {title: '检查失败', icon: CloudOff},
    CHECKING: {title: '检查中', icon: RefreshCw},
}

type VersionCheck = {
    latest?: string, lastKnown?: string, checkedAt: number, retryAfterMillis: number,
    status: Exclude<keyof typeof statuses, 'CHECKING'>
}
const releases = 'https://central.sonatype.com/artifact/com.blr19c.falowp/falowp-bot-system'

/**
 * 仅本次手动检查绕过常规缓存，后续轮询恢复为普通请求。
 * 检查失败时提前重试，保留上次成功的版本供对照。
 */
function useVersionCheck() {
    const [data, setData] = useState<VersionCheck>()
    const [busy, setBusy] = useState(true)
    const [cooldown, setCooldown] = useState(false)
    const [revision, setRevision] = useState(0)
    useEffect(() => {
        const controller = new AbortController()
        const {signal} = controller
        let timer: number
        let unlock: number
        let retryDelay = 60_000
        async function load(manual = false) {
            setBusy(true)
            const path = 'api/system/version' + (manual ? '?refresh=true' : '')
            const result = await request<VersionCheck>(path, undefined, signal).catch(() => undefined)
            if (signal.aborted) return
            setBusy(false)
            setData(previous => result ?? {
                status: 'UNAVAILABLE', lastKnown: previous?.latest ?? previous?.lastKnown,
                checkedAt: Date.now(), retryAfterMillis: 0,
            })
            clearTimeout(unlock)
            const delay = result?.retryAfterMillis ?? 0
            setCooldown(delay > 0)
            if (delay > 0) unlock = window.setTimeout(() => setCooldown(false), delay)
            const retry = !result || result.status === 'UNAVAILABLE'
            timer = window.setTimeout(load, retry ? retryDelay : 3_600_000)
            retryDelay = retry ? Math.min(retryDelay * 2, 900_000) : 60_000
        }
        void load(revision > 0)
        return () => {
            controller.abort()
            clearTimeout(timer)
            clearTimeout(unlock)
        }
    }, [revision])
    return {data, busy, cooldown, refresh: () => setRevision(value => value + 1)}
}

export function SystemVersion({current}: {current?: string}) {
    const {dateTime} = useSystemTime()
    const [open, setOpen] = useState(false)
    const {data, busy, cooldown, refresh} = useVersionCheck()
    const status = busy ? 'CHECKING' : data?.status ?? 'UNAVAILABLE'
    const {title, icon: Icon} = statuses[status]
    const label = current || '版本未知'
    const waiting = status === 'UNAVAILABLE' ? '稍后自动重试' : '刚刚已检查'
    return <>
        <Button variant="ghost" size="sm" className="system-version" data-status={status}
                aria-label={'System ' + label + '，' + title} onPress={() => setOpen(true)}>
            <span>{current || 'System'}</span>
            <Icon className={busy ? 'spin' : undefined}/>
            <span>{title}</span>
        </Button>
        {open && <Dialog title="System 版本" icon={Layers} close={() => setOpen(false)}>
            <dl className="version-details">
                <div><dt>当前版本</dt><dd>{label}</dd></div>
                <div><dt>{data?.lastKnown ? '上次查到的版本' : 'Maven Central 最新版本'}</dt>
                    <dd>{data?.latest ?? data?.lastKnown ?? '—'}</dd></div>
                <div><dt>检查结果</dt><dd role="status">{title}</dd></div>
                {data && <div><dt>检查时间</dt><dd>{dateTime(data.checkedAt)}</dd></div>}
            </dl>
            <div className="actions">
                <a href={releases} target="_blank" rel="noreferrer">查看发布版本<ExternalLink/></a>
                <Button variant="outline" isDisabled={busy || cooldown} onPress={refresh}>
                    <RefreshCw className={busy ? 'spin' : undefined}/>
                    {busy ? '检查中' : cooldown ? waiting : '检查更新'}
                </Button>
            </div>
        </Dialog>}
    </>
}
