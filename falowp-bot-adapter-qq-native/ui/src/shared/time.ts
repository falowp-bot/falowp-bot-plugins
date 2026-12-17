import {createContext, useContext} from 'react'

export const ZoneOffset = createContext(0)

const dayMillis = 86_400_000
const date = new Intl.DateTimeFormat('zh-CN', {timeZone: 'UTC'})
const monthDay = new Intl.DateTimeFormat('zh-CN', {timeZone: 'UTC', month: 'long', day: 'numeric'})
const clock = new Intl.DateTimeFormat('zh-CN', {timeZone: 'UTC', timeStyle: 'short', hour12: false})
const time = new Intl.DateTimeFormat('zh-CN', {timeZone: 'UTC', timeStyle: 'medium', hour12: false})

/**
 * 使用服务端的固定偏移量，展示日期和反查当天零点时不经过浏览器本地时区
 */
export function useSystemTime() {
    const offset = useContext(ZoneOffset) * 1000
    const now = Date.now() + offset
    const today = Math.floor(now / dayMillis)

    function day(seconds: number) {
        const value = seconds * 1000 + offset
        const days = today - Math.floor(value / dayMillis)
        if (days === 0) return '今天'
        if (days === 1) return '昨天'
        return new Date(now).getUTCFullYear() === new Date(value).getUTCFullYear() ? monthDay.format(value) : date.format(value)
    }

    return {
        day,
        today: () => new Date(now).toISOString().slice(0, 10),
        date: (ms: number) => date.format(ms + offset),
        time: (ms: number) => time.format(ms + offset),
        dateTime: (ms?: number) => ms == null ? '—' : date.format(ms + offset) + ' ' + time.format(ms + offset),
        clock: (seconds: number) => clock.format(seconds * 1000 + offset),
        previewTime(seconds: number) {
            const label = day(seconds)
            return label === '今天' ? clock.format(seconds * 1000 + offset) : label
        },
        midnight: (isoDate: string) => (Date.parse(isoDate + 'T00:00:00Z') - offset) / 1000,
    }
}
