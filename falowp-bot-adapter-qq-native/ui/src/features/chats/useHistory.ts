import {useCallback, useEffect, useRef, useState} from 'react'
import {reason, request} from '../../shared/api'
import {type Kind} from '../../shared/contacts'

export type MediaType = 'image' | 'file' | 'video' | 'voice'
export type Media = {
    type: MediaType, index: number, name: string, size: number, duration: number, width: number, height: number
}
export type Message = {
    id: string, time: number, sender: string, name: string, text?: string, own: boolean,
    parts?: (Media | {type: 'text', text: string})[]
}

export const historyVersion = (version?: string) => version?.split(':', 1)[0] ?? ''

// 新页覆盖同 ID 的旧内容，避免发送回执和随后同步的原生消息重复
function merge(previous: Message[], incoming: Message[]) {
    const messages = new Map(previous.map(item => [item.id, item]))
    for (const item of incoming) messages.set(item.id, item)
    return Array.from(messages.values()).sort((a, b) => a.time - b.time)
}

/**
 * 组件按账号、会话类型和号码重新挂载，切换时停止上一会话的请求
 */
export function useHistory(accountId: string, kind: Kind, id: string, active: boolean, version?: string, receipt?: Message) {
    const [items, setItems] = useState<Message[]>()
    const [latest, setLatest] = useState<{id: string, version?: string}>()
    const [error, setError] = useState('')
    const [olderError, setOlderError] = useState('')
    const [more, setMore] = useState(false)
    const exhausted = useRef(false)
    const lastPage = useRef<Message[]>([])
    const [loading, setLoading] = useState(false)
    const [revision, setRevision] = useState(0)
    const refresh = useCallback(() => setRevision(n => n + 1), [])
    const pagination = useRef<AbortController | null>(null)
    const reset = useCallback(() => {
        pagination.current?.abort()
        exhausted.current = false
        lastPage.current = []
        setLoading(false)
        setItems(undefined)
        setLatest(undefined)
        setMore(false)
        setOlderError('')
        refresh()
    }, [refresh])
    // 其他管理设备清理记录后，旧分页和进行中的查询也必须失效
    const generation = historyVersion(version)
    const previous = useRef(generation)
    useEffect(() => {
        if (generation !== previous.current) {
            previous.current = generation
            reset()
        }
        return () => pagination.current?.abort()
    }, [generation, reset])

    useEffect(() => {
        setLatest(undefined)
        if (!active) return
        if (receipt && !lastPage.current.some(item => item.id === receipt.id)) {
            setItems(current => merge(current ?? [], [receipt]))
        }
        const currentRequest = new AbortController()
        async function load() {
            try {
                const page = await request<Message[]>('api/chats/messages', {kind, id}, currentRequest.signal, accountId)
                if (currentRequest.signal.aborted) return
                // 后台停留过久时两次快照可能不相交，重新从最新一页向前翻，避免拼接出缺失的记录
                const ids = new Set(page.map(item => item.id))
                const gap = lastPage.current.length > 0 && !lastPage.current.some(item => ids.has(item.id))
                if (gap) exhausted.current = false
                lastPage.current = page
                const last = page.at(-1)
                setLatest(last ? {id: last.id, version} : undefined)
                setItems(current => {
                    const previous = current ?? []
                    const start = previous.findIndex(item => ids.has(item.id))
                    const history = gap || start < 0 ? [] : previous.slice(0, start)
                    const pending = receipt && !ids.has(receipt.id) && receipt.time >= (page.at(-1)?.time ?? 0)
                    return merge(history, pending ? [...page, receipt] : page)
                })
                setMore(!exhausted.current && page.length === 30)
                setError('')
            } catch (cause) {
                if (!currentRequest.signal.aborted) setError(reason(cause))
            }
        }
        function visibility() {
            if (!document.hidden) refresh()
        }
        document.addEventListener('visibilitychange', visibility)
        if (!document.hidden) void load()
        return () => {
            document.removeEventListener('visibilitychange', visibility)
            currentRequest.abort()
        }
    }, [accountId, kind, id, active, revision, version, receipt, refresh])

    async function older(beforeInsert: () => void, until?: number) {
        const before = items?.[0]?.id
        if (loading || !before) return
        const controller = new AbortController()
        pagination.current = controller
        setLoading(true)
        try {
            // 按日期向前查找，每次最多读取十页，不在后台持续翻阅聊天记录
            let cursor = before
            let batch: Message[] = []
            for (let i = 0; i < 10; i++) {
                const page = await request<Message[]>('api/chats/messages', {kind, id, before: cursor}, controller.signal, accountId)
                if (controller.signal.aborted) return
                batch = [...page, ...batch]
                const first = page[0]
                exhausted.current = page.length < 30 || first?.id === cursor
                if (exhausted.current || !until || !first || first.time <= until) break
                cursor = first.id
            }
            beforeInsert()
            setItems(current => merge(batch, current ?? []))
            setMore(!exhausted.current)
            setOlderError('')
        } catch (cause) {
            if (!controller.signal.aborted) setOlderError(reason(cause))
        } finally {
            if (!controller.signal.aborted) setLoading(false)
        }
    }
    const visibleId = latest && latest.version === version && latest.id === items?.at(-1)?.id ? latest.id : undefined
    return {items, error, refresh, reset, older, olderError, more, loading, visibleId}
}
