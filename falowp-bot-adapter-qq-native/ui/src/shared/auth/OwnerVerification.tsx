import {Button, Spinner} from '@heroui/react'
import {Eye, EyeOff, Fingerprint, KeyRound, ShieldCheck} from 'lucide-react'
import {useContext, useEffect, useState} from 'react'
import {request} from '../api'
import {FieldError} from '../ui/Form'
import {IconButton} from '../ui/IconButton'
import {canUsePasskeys, keyError, Verification, verifyOwner} from './auth'

/**
 * 只有服务端确认的当前会话可跳过复核，管理密码和凭据不在浏览器持久化
 */
export function OwnerVerification({requirePassword = false}: {requirePassword?: boolean}) {
    const verification = useContext(Verification)
    const verified = !requirePassword && verification?.verified
    const [available, setAvailable] = useState(false)
    const [visible, show] = useState(false)
    const [busy, setBusy] = useState(false)
    const [error, setError] = useState('')
    useEffect(() => {
        if (requirePassword || !canUsePasskeys || verified) return
        const controller = new AbortController()
        request<{available: boolean}>('api/verification/options', {}, controller.signal)
            .then(result => setAvailable(result.available)).catch(() => setAvailable(false))
        return () => controller.abort()
    }, [requirePassword, verified])
    async function verify() {
        setBusy(true)
        setError('')
        try {
            await verifyOwner()
            verification?.refresh()
        } catch (cause) {
            setError(keyError(cause))
        } finally {
            setBusy(false)
        }
    }
    if (verified) return <small className="owner-verified"><ShieldCheck/>身份已验证</small>
    return <div className="owner-verification">
        <div className="spread">
            <strong>身份验证</strong>
            {!requirePassword && available && <Button type="button" variant="ghost" size="sm"
                isDisabled={busy} onPress={verify}>{busy ? <Spinner size="sm"/> : <Fingerprint/>}使用通行密钥</Button>}
        </div>
        <div className="confirm-field">
            <KeyRound/>
            <input aria-label="验证管理密码" name="password" type={visible ? 'text' : 'password'}
                placeholder="输入管理密码" required maxLength={1024} autoComplete="current-password"/>
            <IconButton size="sm" aria-label={visible ? '隐藏管理密码' : '显示管理密码'}
                onPress={() => show(!visible)}>{visible ? <EyeOff/> : <Eye/>}</IconButton>
        </div>
        <FieldError name="password" message="请输入管理密码"/>
        {error && <p className="error" role="alert">{error}</p>}
        <small>{requirePassword ? '授予所有者权限或开启通行密钥复核时，请输入管理密码' : '验证通过后，5 分钟内无需再次验证'}</small>
    </div>
}
