import {Database, History, Trash2} from 'lucide-react'
import {type SubmitEvent, useContext, useState} from 'react'
import {reason, request, RequestError} from '../../shared/api'
import {Verification} from '../../shared/auth/auth'
import {OwnerVerification} from '../../shared/auth/OwnerVerification'
import {nameOf, type Peer} from '../../shared/contacts'
import {Check} from '../../shared/ui/Controls'
import {Form, FormActions} from '../../shared/ui/Form'
import {Dialog, MenuGroup, MenuRow} from '../../shared/ui/PanelDialog'
import {summary} from './ChatActions'
import type {Message} from './useHistory'

type Action = 'delete' | 'clear' | 'archive'
const titles = {delete: '删除这条记录', clear: '清空 NTQQ 聊天记录', archive: '清理适配器消息副本'}
const results = {delete: '已删除这条 NTQQ 记录', clear: '已清空 NTQQ 聊天记录', archive: '已清理适配器消息副本'}

type Props = {
    accountId: string, peer: Peer, message?: Message, latest?: string, close: () => void, back: () => void,
    done: (note: string, native: boolean) => void
}

function failure(cause: unknown) {
    if (cause instanceof RequestError) {
        if (cause.status === 403) return '无法确认操作权限，请使用所有者账号重新验证'
        if (cause.status === 409) return '聊天记录已更新，本次未删除任何消息，请刷新后重新确认'
        if (cause.status === 501) return '当前 NTQQ 版本不支持这项操作，消息未删除'
        if (cause.status < 500) return reason(cause)
    }
    return '暂时无法确认清理结果，请关闭窗口并刷新记录，避免重复操作'
}

export function HistoryDialog({accountId, peer, message, latest, close, back, done}: Props) {
    const verification = useContext(Verification)
    const [action, choose] = useState<Action | undefined>(message ? 'delete' : undefined)
    const [confirmed, confirm] = useState(false)
    const [busy, setBusy] = useState(false)
    const [error, setError] = useState('')
    const [blocked, setBlocked] = useState(false)
    const caption = nameOf(peer) + ' · ' + (peer.kind === 'groups' ? '群聊 ' : '私聊 ') + peer.id
    function previous() {
        if (message || !action) return back()
        choose(undefined)
        confirm(false)
        setError('')
        setBlocked(false)
    }

    async function submit(event: SubmitEvent<HTMLFormElement>) {
        if (!action || !confirmed || busy || blocked) return
        setBusy(true)
        setError('')
        try {
            await request('api/chats/history', {
                kind: peer.kind, id: peer.id, action, confirmed, message: message?.id,
                latest: action === 'clear' ? latest : undefined, password: new FormData(event.currentTarget).get('password'),
            }, undefined, accountId)
            verification?.refresh()
            done(results[action], action !== 'archive')
        } catch (cause) {
            setError(failure(cause))
            setBlocked(!(cause instanceof RequestError && cause.status === 403))
            verification?.refresh()
        } finally {
            setBusy(false)
        }
    }

    return <Dialog icon={History} title={action ? titles[action] : '管理聊天记录'} caption={caption}
                   back={previous} busy={busy} close={close}>
        {!action ? <div className="chat-actions">
            <MenuGroup title="NTQQ 客户端">
                {latest ? <MenuRow title={titles.clear} detail="清空此会话的所有记录，包括未加载的历史消息"
                    icon={Trash2} tone="orange" open={() => choose('clear')}/>
                    : <p className="menu-callout">请先刷新聊天记录，确认最新消息后再清理</p>}
            </MenuGroup>
            <MenuGroup title="QQ Native 适配器">
                <MenuRow title={titles.archive} detail="仅清理用于引用和通知的消息副本" icon={Database}
                    tone="violet" open={() => choose('archive')}/>
            </MenuGroup>
        </div> : <Form className="dialog-form" onSubmit={submit}>
            {message && <p className="action-preview">{summary(message).slice(0, 180)}</p>}
            {action === 'archive' ? <p>将清空账号 {accountId} 在当前会话的全部适配器消息副本。NTQQ 聊天记录会保留，但引用旧消息和查看撤回通知时可能缺少原文</p>
                : <p>将从账号 {accountId} 的 NTQQ 中删除{message ? '这条消息记录' : '此会话的全部记录，包括未加载的消息'}。
                    这不会撤回消息或清除适配器保存的副本。其他设备或漫游记录同步后，消息可能再次出现</p>}
            <Check checked={confirmed} change={confirm}>我已核对会话，并了解管理台无法恢复已删除的记录</Check>
            <OwnerVerification/>
            {error && <p role="alert" className="error">{error}</p>}
            <FormActions danger busy={busy} disabled={!confirmed || blocked} cancel={close} submit={titles[action]}/>
        </Form>}
    </Dialog>
}
