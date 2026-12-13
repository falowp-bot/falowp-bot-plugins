import {Button, Spinner} from '@heroui/react'
import {RefreshCw} from 'lucide-react'

type Resource = {busy: boolean, updated?: Date, refresh: () => void}

export function Heading({title, resource}: {title: string, resource: Resource}) {
    return <div className="heading">
        <h1>{title}</h1>
        <div className="row">
            {resource.updated && <small>更新于 {resource.updated.toLocaleTimeString('zh-CN', {hour12: false})}</small>}
            <Button variant="outline" className="refresh" onPress={resource.refresh} isDisabled={resource.busy}>
                <RefreshCw className={resource.busy ? 'spin' : ''}/>刷新
            </Button>
        </div>
    </div>
}

export function Loading({error}: {error: string}) {
    return <div className="center" role="status">{error || <Spinner aria-label="正在加载"/>}</div>
}
