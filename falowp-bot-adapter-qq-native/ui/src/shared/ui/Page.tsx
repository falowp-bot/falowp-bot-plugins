import {Button, Spinner} from '@heroui/react'
import {RefreshCw} from 'lucide-react'
import type {ReactNode} from 'react'
import {useSystemTime} from '../time'

type Resource = {busy: boolean, updated?: Date, refresh: () => void}

export function Heading({title, resource, children}: {title: string, resource: Resource, children?: ReactNode}) {
    const {time} = useSystemTime()
    return <div className="heading">
        <h1>{title}</h1>
        {children}
        <div className="row">
            {resource.updated && <small>更新于 {time(resource.updated.getTime())}</small>}
            <Button variant="outline" className="refresh" onPress={resource.refresh} isDisabled={resource.busy}>
                <RefreshCw className={resource.busy ? 'spin' : ''}/>刷新
            </Button>
        </div>
    </div>
}

export function Loading({error}: {error: string}) {
    return <div className="center" role="status">{error || <Spinner aria-label="正在加载"/>}</div>
}
