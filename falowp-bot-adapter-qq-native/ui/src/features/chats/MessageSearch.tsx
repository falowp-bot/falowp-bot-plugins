import {Button, type DateValue} from '@heroui/react'
import {ChevronDown, ChevronUp, Search, X} from 'lucide-react'
import {useEffect, useState, type RefObject} from 'react'
import {IconButton} from '../../shared/ui/IconButton'
import {DateFilter} from './DateFilter'
import type {Message} from './useHistory'

type Props = {more: boolean, loading: boolean, earlier: (until?: number) => void, items?: Message[], view: RefObject<HTMLDivElement | null>, close: () => void}

/**
 * 搜索当前会话已加载的文字、发送人和附件名，不向服务端传递搜索内容
 */
export function MessageSearch({items, view, close, more, loading, earlier}: Props) {
    const [date, setDate] = useState<DateValue | null>(null)
    const [query, setQuery] = useState('')
    const [selected, select] = useState<string>()
    const keyword = query.trim().toLowerCase()
    const start = date ? new Date(date.toString() + 'T00:00:00').getTime() / 1000 : undefined
    const end = new Date((start ?? 0) * 1000)
    end.setDate(end.getDate() + 1)
    const matches = !keyword && !date ? [] : items?.filter(item => {
        if (start && (item.time < start || item.time >= end.getTime() / 1000)) return false
        const parts = item.parts?.map(part => part.type === 'text' ? part.text : part.name)
        return [item.text, item.name, ...(parts ?? [])].join(' ').toLowerCase().includes(keyword)
    }) ?? []
    const current = matches.findIndex(item => item.id === selected)
    const index = current < 0 ? matches.length - 1 : current
    const hit = matches[index]?.id
    function move(step: number) {
        if (matches.length) select(matches[(index + step + matches.length) % matches.length].id)
    }
    useEffect(() => {
        if (!hit) return
        const node = view.current?.querySelector<HTMLElement>('[data-message="' + CSS.escape(hit) + '"]')
        if (!node) return
        node.classList.add('found')
        node.scrollIntoView({block: 'center', behavior: matchMedia('(prefers-reduced-motion: reduce)').matches ? 'instant' : 'smooth'})
        return () => node.classList.remove('found')
    }, [hit, view])

    return <div className="message-search row" onKeyDown={event => {
        if (!event.currentTarget.contains(event.target as Node) || event.nativeEvent.isComposing) return
        if (event.key === 'Escape') close()
        if (event.key === 'Enter' && event.target instanceof HTMLInputElement) move(event.shiftKey ? 1 : -1)
    }}>
        <DateFilter date={date} change={value => { setDate(value); select(undefined) }}/>
        {more && (!start || (items?.[0]?.time ?? 0) > start) &&
            <Button size="sm" variant="ghost" isDisabled={loading} onPress={() => earlier(start)}>{loading ? '加载中' : '查更早'}</Button>}
        <label className="search"><Search/>
            <input autoFocus value={query} placeholder="查找已加载的消息" aria-label="查找已加载的消息"
                   onChange={event => {setQuery(event.target.value); select(undefined)}}/>
            {(date || keyword) && <small role="status">{index + 1} / {matches.length}</small>}
        </label>
        <IconButton className="icon" aria-label="上一条" isDisabled={!hit} onPress={() => move(-1)}><ChevronUp/></IconButton>
        <IconButton className="icon" aria-label="下一条" isDisabled={!hit} onPress={() => move(1)}><ChevronDown/></IconButton>
        <IconButton className="icon" aria-label="关闭查找" onPress={close}><X/></IconButton>
    </div>
}
