export const phases = {
    PREPARING: '准备运行环境',
    WAITING_QR: '正在更新二维码',
    SCAN: '等待扫码',
    CONNECTING: '正在登录',
    ONLINE: '在线',
    RECONNECTING: '正在重连',
    KICKED: '已被强制下线',
    ERROR: '登录失败',
    RETRYING: '等待重试',
}

export type Session = {
    phase: keyof typeof phases
    message: string
    restricted: boolean
    qr?: string
    accountId?: string
    nickname?: string
    onlineSince?: number
    onlineSeconds?: number
}
