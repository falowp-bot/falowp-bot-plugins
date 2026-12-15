import {useEffect, useRef, type RefObject} from 'react'
import {request} from '../../shared/api'
import {keyOf, type Peer} from '../../shared/contacts'

/**
 * 只有最新一条消息进入前台可见区域后才确认会话已读。
 * 打开历史、切换账号或在后台加载消息均不提交回执。
 */
export function useReadReceipt(view: RefObject<HTMLDivElement | null>, accountId: string, peer: Peer,
                               latest: string | undefined, refresh: () => void, notify: (text: string) => void) {
    const confirmed = useRef('')
    const {kind, id} = peer
    useEffect(() => {
        const key = accountId + '/' + keyOf({kind, id}) + '/' + latest
        const container = view.current
        if (!latest || !container || confirmed.current === key) return
        const row = container.querySelector<HTMLElement>(`[data-message="${CSS.escape(latest)}"]`)
        if (!row) return
        const controller = new AbortController()
        let visible = false
        let sending = false
        async function acknowledge() {
            if (!visible || document.hidden || !document.hasFocus() || sending || confirmed.current === key) return
            sending = true
            try {
                await request('api/chats/action', {kind, id, action: 'read'}, controller.signal, accountId)
                if (controller.signal.aborted) return
                confirmed.current = key
                refresh()
            } catch {
                if (!controller.signal.aborted) notify('已读状态同步失败，可在会话详情中重试')
            } finally {
                sending = false
            }
        }
        const observer = new IntersectionObserver(([entry]) => {
            visible = entry.isIntersecting && entry.intersectionRect.height > 0
            if (visible) void acknowledge()
        })
        observer.observe(row)
        window.addEventListener('focus', acknowledge)
        document.addEventListener('visibilitychange', acknowledge)
        return () => {
            controller.abort()
            observer.disconnect()
            window.removeEventListener('focus', acknowledge)
            document.removeEventListener('visibilitychange', acknowledge)
        }
    }, [accountId, kind, id, latest, refresh, notify, view])
}
