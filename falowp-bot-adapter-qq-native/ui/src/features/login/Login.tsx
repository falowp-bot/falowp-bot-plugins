import {Button, Input, Label, Spinner, TextField} from '@heroui/react'
import {Eye, EyeOff, Fingerprint, LogIn, ShieldCheck} from 'lucide-react'
import {useEffect, useRef, useState, type SubmitEvent} from 'react'
import landscape from '../../assets/spring.webp'
import {reason, request, RequestError} from '../../shared/api'
import {canUsePasskeys, keyError, signInWithLiguang, signInWithPasskey} from '../../shared/auth/auth'
import {Brand, ThemeButton} from '../../shared/ui/Brand'
import {Form, FieldError} from '../../shared/ui/Form'
import {IconButton} from '../../shared/ui/IconButton'
import {Dialog} from '../../shared/ui/PanelDialog'
import './login.css'

export function Login({onLogin, message, automatic}: {onLogin: () => void, message: string, automatic: boolean}) {
    const [visible, setVisible] = useState(false)
    const [busy, setBusy] = useState(false)
    const [help, setHelp] = useState(false)
    const [error, setError] = useState(message)
    const secure = location.protocol === 'https:' || ['localhost', '127.0.0.1'].includes(location.hostname)

    const [botName, setBotName] = useState('')
    const [minutes, setMinutes] = useState<number>()
    const [passkey, setPasskey] = useState(false)
    const prompt = useRef<AbortController | null>(null)
    const interacted = useRef(false)

    function dismissPrompt() {
        interacted.current = true
        prompt.current?.abort()
        prompt.current = null
    }

    async function offerPasskey(mode: 'preferred' | 'autofill') {
        if (prompt.current || document.hidden) return
        const controller = new AbortController()
        prompt.current = controller
        try {
            const authenticated = await signInWithPasskey(mode, controller.signal)
            if (authenticated && !controller.signal.aborted) onLogin()
        } catch {
            // 取消、设备无可用密钥或浏览器拒绝自动提示时，保留其他登录入口
        } finally {
            if (prompt.current === controller) prompt.current = null
        }
    }

    useEffect(() => {
        if (!secure) return
        const controller = new AbortController()
        request<{botName: string, minutes: number, passkey: boolean, preferPasskey: boolean}>('api/auth/options', {}, controller.signal)
            .then(options => {
                if (controller.signal.aborted) return
                setBotName(options.botName)
                setMinutes(options.minutes)
                if (!canUsePasskeys) return
                setPasskey(options.passkey)
                if (automatic && options.preferPasskey && !interacted.current) void offerPasskey('preferred')
            }).catch(() => {})
        return () => {
            controller.abort()
            prompt.current?.abort()
        }
    }, [secure, automatic])

    async function alternate(method: 'passkey' | 'oauth') {
        if (busy || !secure) return
        dismissPrompt()
        setBusy(true)
        setError('')
        try {
            if (method === 'oauth') await signInWithLiguang()
            else if (await signInWithPasskey('manual')) onLogin()
        } catch (cause) {
            if (method === 'oauth' && cause instanceof RequestError && cause.status === 403) {
                setError('当前站点尚未开放璃光登录，请联系管理台所有者。')
            } else {
                setError(method === 'passkey' ? keyError(cause) : reason(cause))
            }
        } finally {
            setBusy(false)
        }
    }

    async function login(event: SubmitEvent<HTMLFormElement>) {
        event.preventDefault()
        if (busy || !secure) return
        dismissPrompt()
        const form = event.currentTarget
        setBusy(true)
        setError('')
        try {
            await request('api/login', {password: new FormData(form).get('password')})
            form.reset()
            onLogin()
        } catch (cause) {
            setError(cause instanceof RequestError && cause.status === 503
                ? '请先在服务端配置管理密码。' : reason(cause))
        } finally {
            setBusy(false)
        }
    }

    return <main className="welcome">
        <div className="login-wrap">
            <section className="login-card">
                <div className="intro">
                    <Brand name={botName}/>
                    <h1>登录管理台</h1>
                    <p>管理 QQ 会话、查看系统信息和调用能力</p>
                    <img className="landscape" src={landscape} alt=""/>
                </div>
                <Form onSubmit={login}>
                    <TextField name="password" isRequired isDisabled={busy || !secure} className="password">
                        <Label>管理密码</Label>
                        <Input type={visible ? 'text' : 'password'} autoComplete="current-password webauthn" maxLength={1024}
                               onFocus={() => {
                                   interacted.current = true
                                   if (passkey) void offerPasskey('autofill')
                               }} onChange={dismissPrompt}/>
                        <IconButton className="icon"
                                aria-label={visible ? '隐藏密码' : '显示密码'} onPress={() => setVisible(!visible)}>
                            {visible ? <EyeOff/> : <Eye/>}
                        </IconButton>
                    </TextField>
                    <FieldError name="password" message="请输入管理密码"/>
                    {(!secure || error) && <p className="error" role="alert">
                        {secure ? error : '请使用 HTTPS 或本机地址访问管理台。'}
                    </p>}
                    <div className="hint"><ShieldCheck/>{minutes ? '登录后 ' + minutes + ' 分钟自动退出管理台' : '请使用受信任的设备登录'}</div>
                    <div className="login-actions">
                        <Button variant="ghost" type="button" onPress={() => { dismissPrompt(); setHelp(true) }}>如何获取密码？</Button>
                        <Button type="submit" isDisabled={busy || !secure}>{busy && <Spinner size="sm"/>}登录</Button>
                    </div>
                    <div className="other-logins">
                        <Button variant="outline" type="button" isDisabled={busy || !secure}
                                onPress={() => alternate('oauth')}><LogIn/>璃光账号登录</Button>
                        {passkey && <Button variant="outline" type="button" isDisabled={busy || !secure}
                                onPress={() => alternate('passkey')}><Fingerprint/>通行密钥</Button>}
                    </div>
                </Form>
            </section>
            <footer><span>Falowp Bot</span><ThemeButton/></footer>
        </div>
        {help && <Dialog title="管理台登录" close={() => setHelp(false)}>
            <p>使用部署时在 <code>application.yaml</code> 中设置的 <code>bot.system.web.auth</code> 管理密码。请勿输入 QQ 密码。</p>
            <p>忘记密码时，请联系部署管理员更换密码并重启服务。登录管理台后可通过手机 QQ 扫码连接账号。</p>
        </Dialog>}
    </main>
}
