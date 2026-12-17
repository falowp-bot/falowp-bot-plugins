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
const titles = {delete: '删除这条记录', clear: '清空 NTQQ 聊天记录', archive: '清理适配器原文'}
const results = {delete: '已删除这条 NTQQ 记录', clear: '已清空 NTQQ 聊天记录', archive: '已清理适配器原文'}

type Props = {
    accountId: string, peer: Peer, message?: Message, latest?: string, close: () => void, back: () => void,
    done: (note: string, native: boolean) => void
}

function failure(cause: unknown) {
    if (cause instanceof RequestError) {
        if (cause.status === 403) return '验证失败或会话无权操作，请检查所有者身份。'
        if (cause.status === 409) return '消息已变化，未执行删除。请刷新聊天记录后重新确认。'
        if (cause.status === 501) return '当前 NTQQ 版本不支持这项操作，未执行删除。'
        if (cause.status < 500) return reason(cause)
    }
    return '无法确认清理结果，请关闭窗口并刷新核对，避免重复操作。'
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
                    : <p className="menu-callout">当前没有可确认的消息，请先刷新聊天记录。</p>}
            </MenuGroup>
            <MenuGroup title="QQ Native 适配器">
                <MenuRow title={titles.archive} detail="仅清理用于引用和通知的消息副本" icon={Database}
                    tone="violet" open={() => choose('archive')}/>
            </MenuGroup>
        </div> : <Form className="dialog-form" onSubmit={submit}>
            {message && <p className="action-preview">{summary(message).slice(0, 180)}</p>}
            {action === 'archive' ? <p>清理账号 {accountId} 在此会话保存的全部原文。旧消息的引用和撤回通知可能缺少内容，NTQQ 聊天窗口仍会保留记录。</p>
                : <p>将从账号 {accountId} 的 NTQQ 中删除{message ? '这条消息记录' : '此会话的全部记录，包括未加载的消息'}。
                    不会撤回消息，也不会清理适配器原文。其他设备或漫游同步可能让消息重新出现。</p>}
            <Check checked={confirmed} change={confirm}>我已核对会话，了解管理台无法还原</Check>
            <OwnerVerification/>
            {error && <p role="alert" className="error">{error}</p>}
            <FormActions danger busy={busy} disabled={!confirmed || blocked} cancel={close} submit={titles[action]}/>
        </Form>}
    </Dialog>
}
