import {
    Album, Bot, Boxes, Cloud, ContactRound, FolderOpen, Languages, LayoutGrid, MessagesSquare, MonitorCog,
    Puzzle, Share2, ShieldCheck, Tv, Users, UserRoundCog, type LucideIcon,
} from 'lucide-react'

export type Schema = {
    additionalProperties?: boolean | Schema, type?: string | string[], required?: string[], description?: string,
    items?: Schema, properties?: Record<string, Schema>, default?: unknown, enum?: unknown[]
}
export type Capability = {
    id: string, name: string, category?: string, desc: string, readOnly: boolean, auth: string,
    inputSchema: Schema, outputSchema: Schema
}

// 图标只用于展示。分类由注册方声明，新增分类默认使用扩展图标。
const icons = new Map<string, LucideIcon>([
    ['系统管理', MonitorCog], ['机器人', Bot], ['账号与好友', ContactRound], ['消息与会话', MessagesSquare],
    ['分享卡片', Share2], ['群文件', FolderOpen], ['群相册', Album], ['群聊与成员', Users],
    ['群管理', ShieldCheck], ['QQ 空间', Cloud], ['哔哩哔哩', Tv], ['用户管理', UserRoundCog],
    ['翻译', Languages], ['对象存储', Boxes],
])

export const all = {key: '', name: '全部能力', icon: LayoutGrid}

export function titleOf(tool: Capability) {
    return tool.name.replace(/^adapter-qq-native（本地 QQ \/ QQNT）：/, '')
}

export function requiresTarget(id: string) {
    return id.startsWith('qqnative.') || id.startsWith('system.bot.') && id !== 'system.bot.list'
}

export function catalog(tools: Capability[]) {
    const groups = new Map<string, Capability[]>()
    for (const tool of tools) {
        const category = tool.category?.trim() || '其他扩展'
        const group = groups.get(category)
        if (group) group.push(tool)
        else groups.set(category, [tool])
    }
    // 分类内先列查询，再列写操作，系统状态作为默认入口。
    const order = [...icons.keys()]
    const rank = (name: string) => icons.has(name) ? order.indexOf(name) : order.length
    return Array.from(groups, ([name, items]) => ({
        key: name,
        name,
        icon: icons.get(name) ?? Puzzle,
        tools: items.sort((a, b) => Number(b.id === 'system.status') - Number(a.id === 'system.status')
            || Number(b.readOnly) - Number(a.readOnly)),
    })).sort((a, b) => rank(a.name) - rank(b.name) || a.name.localeCompare(b.name, 'zh-CN'))
}
