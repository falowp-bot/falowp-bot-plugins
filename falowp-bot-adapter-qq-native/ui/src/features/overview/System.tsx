import {Button} from '@heroui/react'
import {
    Cable, CalendarClock, ChevronDown, ChevronRight, Clock3, Cpu, HardDrive, Layers, Maximize2, MemoryStick,
    Puzzle, Server, SlidersHorizontal, Wrench,
} from 'lucide-react'
import {useContext, useState, type ReactNode} from 'react'
import {useSystemTime} from '../../shared/time'
import {useResource} from '../../shared/api'
import {IsOwner} from '../../shared/auth/auth'
import {CopyButton} from '../../shared/ui/CopyButton'
import {Heading, Loading} from '../../shared/ui/Page'
import {CloseMenu, PanelDialog, MenuNote} from '../../shared/ui/PanelDialog'
import {SearchBox} from '../../shared/ui/SearchBox'
import {ActionDialog, OwnerAction, SystemActions, type Action} from './ActionDialog'
import {RuntimeConfig} from './RuntimeConfig'
import {SystemVersion} from './SystemVersion'

type Component = {
    kind: 'adapter' | 'plugin' | 'utility', id: string, name: string, state: string, tag?: string, version?: string,
    running?: number, handlers?: number, enabledHandlers?: number, schedules?: number
}
type Trigger = {kind: 'cron', cron: string, greeting: boolean}
    | {kind: 'periodic', period: string, delay: string, fixedRate: boolean, greeting: boolean}
    | {kind: 'init' | 'custom'}
type Schedule = {id: string, name: string, owner: string, trigger: Trigger}
type Snapshot = {
    systemVersion?: string
    uptime: number, started: number, zone: string, java: string, vm: string, vendor: string,
    os: string, osVersion: string, arch: string, processors: number, cpu?: number, systemCpu?: number, cpuTime?: number,
    threads: number, peakThreads: number, daemonThreads: number, classes: number, openFiles?: number, fileLimit?: number,
    used: number, committed: number, max?: number, nonHeap: number, memoryTotal?: number, memoryFree?: number,
    diskTotal?: number, diskAvailable?: number, collectors: {name: string, count?: number, millis?: number}[],
    components: Component[], schedules: Schedule[], scheduleOffset: string
}

const states: Record<string, string> = {
    STARTING: '启动中', RUNNING: '已注册', STOPPING: '停止中', STOPPED: '已停止', FAILED: '异常',
    ENABLED: '已启用', DISABLING: '停用中', DISABLED: '已停用', ENABLING: '启用中',
}

function duration(ms: number) {
    const minutes = Math.floor(ms / 60000)
    if (minutes === 0) return Math.floor(ms / 1000) + ' 秒'
    const hours = Math.floor(minutes / 60)
    if (hours >= 24) return Math.floor(hours / 24) + ' 天 ' + hours % 24 + ' 小时'
    return (hours ? hours + ' 小时 ' : '') + minutes % 60 + ' 分钟'
}

function bytes(size?: number) {
    if (size == null) return '—'
    if (size < 2 ** 30) return Math.round(size / 2 ** 20) + ' MiB'
    return (size / 2 ** 30).toFixed(1) + ' GiB'
}

function percent(value?: number) {
    return value == null ? '—' : (value * 100).toFixed(1) + '%'
}

function RuntimeDetails({data, full = false}: {data: Snapshot, full?: boolean}) {
    const {dateTime} = useSystemTime()
    const fields = [
        ['操作系统', data.os + ' ' + data.osVersion],
        ['环境内存 · 空闲 / 总量', bytes(data.memoryFree) + ' / ' + bytes(data.memoryTotal)],
        ['环境 CPU 占用', percent(data.systemCpu)],
        ['JVM 线程 · 当前 / 峰值', data.threads + ' / ' + data.peakThreads],
        ['已分配堆内存', bytes(data.committed)],
        ['已用非堆内存', bytes(data.nonHeap)],
        ['已加载类', data.classes.toLocaleString()],
        ['进程累计 CPU 时间', data.cpuTime == null ? '—' : duration(data.cpuTime)],
        ['系统时区', 'UTC' + data.scheduleOffset],
        ['JVM 默认时区', data.zone],
        ['JVM 启动时间', dateTime(data.started)],
        ['处理器', data.processors + ' 核 · ' + data.arch],
        ['QQ 数据盘 · 可用 / 总量', bytes(data.diskAvailable) + ' / ' + bytes(data.diskTotal)],
        ['文件描述符 · 已用 / 上限', (data.openFiles?.toLocaleString() ?? '—') + ' / ' + (data.fileLimit?.toLocaleString() ?? '—')],
        ['Java 版本', data.java],
        ['虚拟机', data.vm],
        ['JVM 提供商', data.vendor],
        ['已用堆内存 / 上限', bytes(data.used) + ' / ' + bytes(data.max)],
        ['守护线程', data.daemonThreads.toLocaleString()],
    ]
    return <>
        <dl className={full ? 'runtime-grid' : 'runtime-summary'}>
            {(full ? fields : fields.slice(0, 10)).map(([label, value]) =>
                <div key={label}><dt>{label}</dt><dd>{value}</dd></div>)}
        </dl>
        {full && <>
            <h3>垃圾回收</h3>
            <dl className="runtime-grid">
                {data.collectors.map(({name, count, millis}) => <div key={name}>
                    <dt>{name}</dt><dd>{count == null ? '—' : count + ' 次回收'} · {millis == null ? '—' : millis + ' ms'}</dd>
                </div>)}
            </dl>
        </>}
    </>
}

const types = {
    adapter: {label: '适配器', icon: Cable},
    plugin: {label: '业务插件', icon: Puzzle},
    utility: {label: '工具组件', icon: Wrench},
}

function ComponentRow({item}: {item: Component}) {
    const {icon: Icon, label} = types[item.kind]
    const counts = [
        item.handlers ? '消息处理器 ' + item.enabledHandlers + '/' + item.handlers + ' 已启用' : '',
        item.schedules ? item.schedules + ' 项定时任务' : '',
        item.running ? item.running + ' 项活动任务' : '',
    ].filter(Boolean).join(' · ')
    return <details>
        <summary>
            <span className="module-icon" data-kind={item.kind}><Icon/></span>
            <span className="module-name"><strong>{item.name || item.id.split('.').pop()}</strong>
                <small>{[label, item.tag, item.version].filter(Boolean).join(' · ')}</small>
            </span>
            <span className={'pill ' + (item.state === 'FAILED' ? 'warning' :
                ['ENABLED', 'RUNNING'].includes(item.state) ? 'good' : '')}>
                {states[item.state] || item.state}
            </span>
            <ChevronDown/>
        </summary>
        <div className="module-detail">
            {item.version && <small>模块版本　{item.version}</small>}
            {counts && <small>{counts}</small>}
            <div className="row"><code>{item.id}</code><CopyButton text={item.id}/></div>
            {item.kind === 'plugin' && ['ENABLED', 'DISABLED'].includes(item.state) && <OwnerAction action={{
                id: 'system.plugin.enable', input: {id: item.id, enable: item.state !== 'ENABLED'},
                title: item.state === 'ENABLED' ? '停用插件' : '启用插件', detail: item.name || item.id,
                danger: item.state === 'ENABLED',
            }}/>}
        </div>
    </details>
}

function timing(trigger: Trigger) {
    switch (trigger.kind) {
        case 'cron': {
            const daily = /^0 (\d{1,2}) (\d{1,2}) \* \* [*?]$/.exec(trigger.cron)
            return daily ? '每天 ' + daily[2].padStart(2, '0') + ':' + daily[1].padStart(2, '0') : 'Cron · ' + trigger.cron
        }
        case 'periodic': return (trigger.fixedRate ? '固定周期 ' : '执行后间隔 ') + trigger.period
        case 'init': return '应用启动后'
        case 'custom': return '自定义调度'
    }
}

function ScheduleRow({item, offset}: {item: Schedule, offset: string}) {
    const {trigger} = item
    return <details>
        <summary>
            <span className="module-icon"><CalendarClock/></span>
            <span className="module-name"><strong>{item.name}</strong>
                <small>
                    {timing(trigger)}{trigger.kind === 'cron' && ' · UTC' + offset}
                    {'greeting' in trigger && trigger.greeting && ' · 跟随系统作息'}
                </small>
            </span>
            <ChevronDown/>
        </summary>
        <div className="module-detail">
            {trigger.kind === 'cron' && <small>Cron 表达式　{trigger.cron}</small>}
            {trigger.kind === 'periodic' && <small>首次延迟　{trigger.delay}</small>}
            <small>所属组件　{item.owner}</small>
            <div className="row"><code>{item.id}</code><CopyButton text={item.id}/></div>
            <OwnerAction action={{
                id: 'system.task.cancel', input: {id: item.id}, title: '取消任务', danger: true,
                detail: '将停止后续调度，并尝试取消正在执行的「' + item.name + '」任务',
            }}/>
        </div>
    </details>
}

function Registry({data, schedules, configure}: {data: Snapshot, schedules: boolean, configure: () => void}) {
    const owner = useContext(IsOwner)
    const [query, setQuery] = useState('')
    const items = schedules ? data.schedules : data.components
    const searchable = items.length > 5
    const keyword = query.trim().toLowerCase()
    const matches = items.filter(item => {
        if (!searchable || !keyword) return true
        const extra = 'trigger' in item ? [item.owner, timing(item.trigger)] : [item.tag, item.version, types[item.kind].label]
        return [item.name, item.id, ...extra].some(value => value?.toLowerCase().includes(keyword))
    })
    return <>
        <div className="menu-tools">
            {searchable && <SearchBox label={schedules ? '搜索任务、所属组件或时间' : '搜索组件、版本或 ID'}
                                      value={query} change={setQuery}/>}
            {schedules ? <OwnerAction action={{id: 'system.task.create', title: '创建定时任务'}}/> :
                owner && <Button size="sm" variant="outline" onPress={configure}><SlidersHorizontal/>修改运行时配置</Button>}
        </div>
        <ul className="items">
            {matches.map(item => <li key={item.id}>
                {'trigger' in item ? <ScheduleRow item={item} offset={data.scheduleOffset}/> : <ComponentRow item={item}/>}
            </li>)}
            {!matches.length && <li className="center">{items.length ? '没有匹配的结果' :
                schedules ? '暂无定时任务' : '暂无组件'}</li>}
        </ul>
    </>
}

const sections = {runtime: '运行详情', components: '已加载组件', schedules: '定时任务'}

const icons = {runtime: Server, components: Layers, schedules: CalendarClock}

function Runtime({data, accountId, refresh}: {data: Snapshot, accountId?: string, refresh: () => void}) {
    const [action, choose] = useState<Action>()
    const [note, setNote] = useState('')
    const [section, setSection] = useState<keyof typeof sections | 'config'>()
    function dismiss() {
        choose(undefined)
        setSection(undefined)
        setNote('')
    }
    return <>
        <dl className="metrics">
            <div><dt><Clock3/>JVM 运行时间</dt><dd>{duration(data.uptime)}</dd><small>Java {data.java.split('+')[0]}</small></div>
            <div><dt><Cpu/>进程 CPU</dt><dd>{percent(data.cpu)}</dd><small>{data.processors} 核 · {data.arch}</small></div>
            <div><dt><HardDrive/>QQ 数据盘可用</dt><dd>{bytes(data.diskAvailable)}</dd><small>总容量 {bytes(data.diskTotal)}</small></div>
            <div><dt><MemoryStick/>JVM 堆内存</dt><dd>{bytes(data.used)}
                {data.max != null && <small>
                    <span className="limit-divider"> / </span><span className="limit-label">上限 </span>{bytes(data.max)}
                </small>}</dd>
                {data.max != null && <progress aria-label="堆内存占用" max={data.max} value={data.used}/>}
            </div>
        </dl>
        <section className="panel runtime">
            <div className="spread panel-title">
                <h2>运行详情</h2>
                <Button size="sm" variant="ghost" onPress={() => setSection('runtime')}>查看全部<Maximize2/></Button>
            </div>
            <RuntimeDetails data={data}/>
            <div className="registry-links">
                <Button variant="ghost" onPress={() => setSection('components')}>
                    <Layers/>已加载组件<small>{data.components.length}</small><ChevronRight/>
                </Button>
                <Button variant="ghost" onPress={() => setSection('schedules')}>
                    <CalendarClock/>定时任务<small>{data.schedules.length}</small><ChevronRight/>
                </Button>
            </div>
        </section>
        <CloseMenu.Provider value={dismiss}>
            {action ? <ActionDialog action={action} close={() => choose(undefined)}
                accountId={action.id === 'system.task.create' ? accountId : undefined} done={() => {
                    setNote(action.title + '已完成')
                    choose(undefined)
                    refresh()
                }}/> : section === 'config' ? <RuntimeConfig back={() => setSection('components')}/> :
                section && <PanelDialog title={sections[section]} icon={icons[section]} close={dismiss}
                    wide={section === 'runtime'} caption={section === 'schedules' ? '调度时区 UTC' + data.scheduleOffset : undefined}>
                    <div className="system-body">
                        <MenuNote>{note}</MenuNote>
                        {section === 'runtime' ? <RuntimeDetails data={data} full/> :
                            <SystemActions.Provider value={choose}>
                                <Registry data={data} schedules={section === 'schedules'} configure={() => setSection('config')}/>
                            </SystemActions.Provider>}
                    </div>
                </PanelDialog>}
        </CloseMenu.Provider>
    </>
}

export function System({children, refreshContacts, accountId}: {accountId?: string, children?: ReactNode, refreshContacts?: () => void}) {
    const resource = useResource<Snapshot>('api/system', 10000, undefined, true)
    const {data, error} = resource
    return <div className="panels">
        <div className="system-column">
            <Heading title={data && error ? '系统信息 · 刷新失败' : '系统信息'} resource={{...resource, refresh: () => {
                resource.refresh()
                refreshContacts?.()
            }}}>
                {data && <SystemVersion current={data.systemVersion}/>}
            </Heading>
            {data ? <Runtime data={data} accountId={accountId} refresh={resource.refresh}/> : <Loading error={error}/>}
        </div>
        {children}
    </div>
}
