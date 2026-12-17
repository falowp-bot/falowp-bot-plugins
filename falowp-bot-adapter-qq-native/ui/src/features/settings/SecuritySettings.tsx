import {Button} from '@heroui/react'
import {LogOut, ShieldCheck} from 'lucide-react'
import {useState} from 'react'
import {useSystemTime} from '../../shared/time'
import type {Access} from '../../shared/auth/auth'
import {AuditLog} from './AuditLog'
import {Devices} from './Devices'
import {LoginMethods} from './LoginMethods'
import {RequestDiagnostics} from './RequestDiagnostics'
import {NativeRuntime} from './NativeRuntime'
import {QQDevice} from './QQDevice'
import {roles, methods} from './settings'
import './settings.css'

const sections = ['登录方式', 'QQ 设备', '请求诊断', '登录设备', '操作记录'] as const

export function SecuritySettings({access, logout, accountId}: {access: Access, logout: () => void, accountId?: string}) {
    const {time} = useSystemTime()
    const [section, setSection] = useState<typeof sections[number]>('登录方式')
    return <main className="security">
        <div className="spread security-heading">
            <h1>登录与安全</h1>
            {access.role === 'OWNER' && <div className="switcher">
                {sections.map(label => <Button variant="ghost" key={label} aria-pressed={label === section}
                    onPress={() => setSection(label)}>{label}</Button>)}
            </div>}
        </div>
        <section className="panel security-card login-identity">
            <div className="login-identity-icon"><ShieldCheck/></div>
            <div><div className="row"><h2>{access.method === 'password' ? '所有者' : access.name + ' · ' + roles[access.role][0]}</h2><span className="pill good">{methods[access.method]}</span></div>
                <p>{roles[access.role][1]}</p></div>
            <small>本次登录到 {time(access.expiresAt)} 结束</small>
            <Button size="sm" variant="outline" onPress={logout}><LogOut/>退出登录</Button>
        </section>
        {access.role === 'OWNER' && (section === 'QQ 设备' ? <>
            {accountId && <NativeRuntime key={accountId} accountId={accountId}/>}
            <QQDevice/>
        </>
            : section === '请求诊断' ? <RequestDiagnostics key={accountId} accountId={accountId}/>
            : section === '登录设备' ? <Devices/> : section === '操作记录' ? <AuditLog/>
            : <LoginMethods accountId={accountId}/>)}
    </main>
}
