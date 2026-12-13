import {Button} from '@heroui/react'
import {Check, Copy} from 'lucide-react'
import {useEffect, useState} from 'react'

export function CopyButton({text}: {text: string}) {
    const [status, setStatus] = useState('')
    useEffect(() => {
        if (!status) return
        const timer = window.setTimeout(() => setStatus(''), 2000)
        return () => clearTimeout(timer)
    }, [status])
    return <Button variant="ghost" size="sm" aria-label="复制" onPress={async () => {
        try {
            await navigator.clipboard.writeText(text)
            setStatus('已复制')
        } catch {
            setStatus('请手动复制')
        }
    }}>{status === '已复制' ? <Check/> : <Copy/>}{status}</Button>
}
