import {useMemo} from 'react'
import {useResource} from './api'

export type Kind = 'friends' | 'groups'
export type ChatFilter = 'recent' | Kind
export type Contact = {id: string, name: string, members?: number, remark?: string}
export type Peer = Contact & {kind: Kind}
export type Recent = {kind: Kind, id: string, time: number, preview: string, sender: string, unread?: number}

export const clock = new Intl.DateTimeFormat('zh-CN', {hour: '2-digit', minute: '2-digit', hour12: false})
const date = new Intl.DateTimeFormat('zh-CN', {month: 'long', day: 'numeric'})
export const keyOf = (peer: Pick<Peer, 'kind' | 'id'>) => peer.kind + '/' + peer.id
export const nameOf = (peer: Peer) => peer.remark || peer.name || peer.id

export function day(time: number) {
    const value = new Date(time * 1000)
    const now = new Date()
    if (now.toDateString() === value.toDateString()) return '今天'
    now.setDate(now.getDate() - 1)
    if (now.toDateString() === value.toDateString()) return '昨天'
    return value.getFullYear() === new Date().getFullYear() ? date.format(value) : value.toLocaleDateString('zh-CN')
}

export function previewTime(time: number) {
    const label = day(time)
    return label === '今天' ? clock.format(time * 1000) : label
}

export function useDirectory(accountId: string, changes: Record<string, string>) {
    const friends = useResource<Contact[]>('api/contacts/friends', undefined, accountId)
    const groups = useResource<Contact[]>('api/contacts/groups', undefined, accountId)
    const recent = useResource<Recent[]>('api/chats', undefined, accountId, true, JSON.stringify(changes))
    const peers = useMemo(() => {
        const items = new Map<string, Peer>()
        function add(contacts: Contact[] = [], kind: Kind) {
            for (const item of contacts) {
                const peer = {...item, kind}
                items.set(keyOf(peer), peer)
            }
        }
        add(friends.data, 'friends')
        add(groups.data, 'groups')
        return items
    }, [friends.data, groups.data])
    function refresh() {
        friends.refresh()
        groups.refresh()
        recent.refresh()
    }
    return {friends, groups, recent, peers, refresh, changes}
}

export type Directory = ReturnType<typeof useDirectory>
