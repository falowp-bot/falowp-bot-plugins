import {type Access, type AccountBinding} from '../../shared/auth/auth'

export type Permissions = {chats?: string[], capabilities?: string[]}
export type Policy = {minutes: number, idle: number, passkeys: boolean}
export const roles = {
    VIEWER: ['观察者', '仅查看系统信息'],
    CHAT: ['会话成员', '查看系统信息、读取和发送 QQ 消息'],
    ADMIN: ['管理员', '可访问全部会话，默认仅可调用可委派的只读能力'],
    OWNER: ['所有者', '拥有与管理密码登录相同的权限，可管理 QQ 账号、会话、能力和登录权限。敏感操作仍需验证身份'],
}
export const methods = {password: '管理密码', passkey: '通行密钥', oauth: '璃光账号'}
export const titles = {
    configure: '配置璃光登录', disconnect: '移除璃光应用', allow: '确认添加璃光账号', register: '添加通行密钥',
    policy: '登录策略', role: '更改权限', remove: '撤销登录权限', reset: '重置登录配置',
}

export type Entry = {
    id: string, name: string, role: Access['role'], kind: 'passkey' | 'oauth',
    ownerVerification: boolean, origin: string, subject?: string, createdAt: number, permissions: Permissions
}
export type SettingsData = {
    policy: Policy, locked?: boolean, app?: {clientId: string, origin: string, enabled: boolean}, credentials: Entry[]
}
export type Edit = {action: keyof typeof titles, entry?: Entry, binding?: AccountBinding}
export const callback = location.origin + '/qq-native/'
