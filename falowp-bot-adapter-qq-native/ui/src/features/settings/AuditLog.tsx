import {Button} from '@heroui/react'
import {RefreshCw} from 'lucide-react'
import {useState} from 'react'
import {useSystemTime} from '../../shared/time'
import {useResource} from '../../shared/api'
import {ChoiceField} from '../../shared/ui/Controls'
import {IconButton} from '../../shared/ui/IconButton'
import {Loading} from '../../shared/ui/Page'
import {SearchBox} from '../../shared/ui/SearchBox'

type Event = {id: number, actor: string, action: string, detail: string, device: string, address: string, time: number, status: number}
export function AuditLog() {
    const {dateTime} = useSystemTime()
    const {data, error, busy, refresh} = useResource<Event[]>('api/settings/audit')
    const [query, setQuery] = useState('')
    const [filter, setFilter] = useState('all')
    const [limit, setLimit] = useState(50)
    const events = data?.filter(item => {
        if (filter === 'login' && !/登录|退出/.test(item.action)) return false
        if (filter === 'failed' && item.status < 400) return false
        return [item.actor, item.action, item.detail, item.address, item.device].join(' ').toLowerCase().includes(query.trim().toLowerCase())
    })
    return <section className="panel security-card audit-list">
        <div className="spread"><h2>操作记录</h2><small>保留 30 天内最近 500 条</small></div>
        <div className="row">
            <SearchBox value={query} change={setQuery} label="查找账号、操作或 IP"/>
            <ChoiceField label="记录类型" compact value={filter} change={setFilter} options={[
                {value: 'all', label: '全部记录'}, {value: 'login', label: '登录与退出'}, {value: 'failed', label: '未成功'},
            ]}/>
            <IconButton aria-label="刷新记录" size="sm" isDisabled={busy} onPress={refresh}><RefreshCw/></IconButton>
        </div>
        {!events ? <Loading error={error}/> : !events.length ? <p>没有匹配的记录</p> :
            events.slice(0, limit).map(item => <div className="security-entry row" key={item.id}>
                <div><strong>{item.action}</strong> <small>{item.detail}</small></div>
                <div><strong>{item.actor}</strong><small>{item.device} · {item.address}</small></div>
                <small>{dateTime(item.time)}</small>
                <span className={'pill ' + (item.status < 400 ? 'good' : 'warning')}>{item.status < 400 ? '成功' : '未成功'}</span>
            </div>)}
        {events && events.length > limit && <Button variant="ghost" onPress={() => setLimit(limit + 50)}>显示更多</Button>}
    </section>
}
