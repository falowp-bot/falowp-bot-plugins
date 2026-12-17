import {Button} from '@heroui/react'
import {ArrowUpCircle, CheckCircle2, CircleHelp, CloudOff, ExternalLink, Layers, RefreshCw} from 'lucide-react'
import {useState} from 'react'
import {useSystemTime} from '../../shared/time'
import {useResource} from '../../shared/api'
import {Dialog} from '../../shared/ui/PanelDialog'

const statuses = {
    CURRENT: {title: '已是最新', icon: CheckCircle2},
    UPDATE_AVAILABLE: {title: '有更新', icon: ArrowUpCircle},
    AHEAD: {title: '本地版本较新', icon: Layers},
    UNKNOWN: {title: '版本未知', icon: CircleHelp},
    UNAVAILABLE: {title: '检查失败', icon: CloudOff},
    CHECKING: {title: '检查中', icon: RefreshCw},
}

type VersionCheck = {latest?: string, checkedAt: number, status: Exclude<keyof typeof statuses, 'CHECKING'>}
const releases = 'https://central.sonatype.com/artifact/com.blr19c.falowp/falowp-bot-system'

/**
 * 版本检查与系统采样分开刷新，仓库不可用时仍可查看当前版本
 */
export function SystemVersion({current}: {current?: string}) {
    const {dateTime} = useSystemTime()
    const [open, setOpen] = useState(false)
    const [manual, setManual] = useState(false)
    const {data, busy, refresh} = useResource<VersionCheck>(
        manual ? 'api/system/version?refresh=true' : 'api/system/version', 3600000
    )
    const status = busy ? 'CHECKING' : data?.status ?? 'UNAVAILABLE'
    const {title, icon: Icon} = statuses[status]
    const label = current || '版本未知'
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
                <div><dt>Maven Central 最新版本</dt><dd>{data?.latest ?? '—'}</dd></div>
                <div><dt>检查结果</dt><dd role="status">{title}</dd></div>
                {data && <div><dt>检查时间</dt><dd>{dateTime(data.checkedAt)}</dd></div>}
            </dl>
            <div className="actions">
                <a href={releases} target="_blank" rel="noreferrer">查看发布版本<ExternalLink/></a>
                <Button variant="outline" isDisabled={busy} onPress={() => manual ? refresh() : setManual(true)}>
                    <RefreshCw className={busy ? 'spin' : undefined}/>检查更新
                </Button>
            </div>
        </Dialog>}
    </>
}
