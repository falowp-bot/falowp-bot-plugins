import {useState} from 'react'

/**
 * 只保存本机显示顺序，列表仍与服务端返回的可见范围取交集
 */
export function usePreferences(key: string) {
    const [values, setValues] = useState<string[]>(() => {
        try {
            const saved = JSON.parse(localStorage.getItem(key) ?? '[]')
            return Array.isArray(saved) ? saved.filter(item => typeof item === 'string') : []
        } catch {
            return []
        }
    })
    function save(next: string[]) {
        setValues(next)
        try { localStorage.setItem(key, JSON.stringify(next)) } catch { /* 隐私模式下仅本页有效 */ }
    }
    function toggle(value: string) {
        save(values.includes(value) ? values.filter(item => item !== value) : [value, ...values])
    }
    function recent(value: string) {
        save([value, ...values.filter(item => item !== value)].slice(0, 20))
    }
    return {values, toggle, recent}
}
