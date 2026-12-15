import {useCallback, useEffect, useState} from 'react'

export class RequestError extends Error {
    constructor(readonly status: number, detail?: string, readonly failureReason?: string) {
        super(detail ?? ({
            400: '参数不正确，请检查输入的内容。',
            401: '管理密码不正确，请重试。',
            413: '附件超过大小限制。',
            403: '当前请求未获授权，请检查访问地址和能力权限。',
            429: '登录尝试过于频繁，请稍等一分钟再试。',
            504: '请求超时，请稍后刷新状态。',
        } as Record<number, string>)[status] ?? '服务暂时不可用，请稍后重试。')
    }
}

export function reason(error: unknown) {
    return error instanceof RequestError ? error.message : '无法连接到管理台，请检查网络后重试。'
}

/**
 * 会话由浏览器管理，不在前端保存密码或令牌
 */
export async function fetchConsole(path: string, body?: unknown, signal?: AbortSignal, accountId?: string,
                                   attachment?: Record<string, string>) {
    const timeout = attachment || path === 'api/chats/media' ? 180000
        : path === 'api/invoke' || path === 'api/chats/send' ? 35000 : 15000
    const res = await fetch('./' + path, {
        cache: 'no-store',
        credentials: 'same-origin',
        signal: AbortSignal.any([AbortSignal.timeout(timeout), ...(signal ? [signal] : [])]),
        headers: {
            'X-Falowp-UI': '1',
            ...(attachment ?? (body ? {'Content-Type': 'application/json'} : {})),
            ...(accountId ? {'X-QQ-Account': accountId} : {}),
        },
        method: body ? 'POST' : 'GET',
        body: body instanceof Blob ? body : JSON.stringify(body),
    })
    if (res.status === 401 && path !== 'api/login' && !signal?.aborted) {
        window.dispatchEvent(new Event('session-expired'))
    }
    if (!res.ok && path === 'api/invoke' && res.headers.get('Content-Type')?.startsWith('application/json')) {
        const failure = await res.json().catch(() => null)
        if (typeof failure?.error === 'string' && typeof failure.reason === 'string') {
            throw new RequestError(res.status, failure.error, failure.reason)
        }
    }
    if (!res.ok) throw new RequestError(res.status)
    return res
}

export async function request<T>(path: string, body?: unknown, signal?: AbortSignal, accountId?: string): Promise<T> {
    const res = await fetchConsole(path, body, signal, accountId)
    if (res.status === 204) return undefined as T
    if (!res.headers.get('Content-Type')?.includes('application/json')) throw new RequestError(503)
    return res.json()
}

/**
 * 切换页面、账号或手动刷新时取消未完成的请求
 */
export function useResource<T>(path: string, interval?: number, accountId?: string, keepOnError = false, version?: string) {
    const [data, setData] = useState<T>()
    const [updated, setUpdated] = useState<Date>()
    const [error, setError] = useState('')
    const [busy, setBusy] = useState(true)
    const [revision, setRevision] = useState(0)
    const refresh = useCallback(() => setRevision(value => value + 1), [])

    useEffect(() => {
        const controller = new AbortController()
        const signal = controller.signal
        let timer: number
        async function load() {
            try {
                const result = await request<T>(path, undefined, signal, accountId)
                if (signal.aborted) return
                setData(result)
                setUpdated(new Date())
                setError('')
            } catch (cause) {
                if (signal.aborted) return
                if (!keepOnError) setData(undefined)
                setError(reason(cause))
            } finally {
                if (!signal.aborted) {
                    setBusy(false)
                    if (interval) timer = window.setTimeout(load, interval)
                }
            }
        }
        setBusy(true)
        void load()
        return () => {
            controller.abort()
            clearTimeout(timer)
        }
    }, [path, interval, accountId, revision, keepOnError, version])
    return {data, updated, error, busy, refresh}
}
