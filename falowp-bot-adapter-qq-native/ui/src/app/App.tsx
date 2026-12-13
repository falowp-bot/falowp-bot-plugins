import {lazy, Suspense, useEffect, useState} from 'react'
import {Login} from '../features/login/Login'
import {request} from '../shared/api'
import {oauthCallback} from '../shared/auth/auth'
import {Loading} from '../shared/ui/Page'

const Console = lazy(() => import('./Console').then(module => ({default: module.Console})))

export function App() {
    const [state, setState] = useState<'loading' | 'login' | 'signedOut' | 'expired' | 'denied' | 'console'>('loading')
    useEffect(() => {
        const expire = () => setState(current => current === 'console' ? 'expired' : 'login')
        const controller = new AbortController()
        window.addEventListener('session-expired', expire)
        const callback = oauthCallback()
        if (callback?.state?.startsWith('bind.')) {
            const channel = new BroadcastChannel(callback.state)
            channel.postMessage(callback.code)
            channel.close()
            // 由发起页收到回调后关闭窗口，避免把正常回调误判为手动取消
            window.setTimeout(() => window.close(), 3000)
        } else if (callback) {
            request('api/auth/finish', callback, controller.signal)
                .then(() => setState('console')).catch(() => setState('denied'))
        } else {
            request('status', undefined, controller.signal).then(() => setState('console')).catch(expire)
        }
        return () => {
            controller.abort()
            window.removeEventListener('session-expired', expire)
        }
    }, [])
    if (state === 'loading') return <Loading error=""/>
    return state === 'console'
        ? <Suspense fallback={<Loading error=""/>}><Console onLogout={() => setState('signedOut')}/></Suspense>
        : <Login automatic={state === 'login'} onLogin={() => setState('console')} message={state === 'expired' ? '会话已失效，请重新登录。'
            : state === 'denied' ? '璃光登录未完成，请确认账号已加入白名单并重新授权。' : ''}/>
}
