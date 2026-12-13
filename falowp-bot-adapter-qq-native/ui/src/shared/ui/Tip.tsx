import {Tooltip} from '@heroui/react'
import type {ReactNode} from 'react'

export function Tip({text, children}: {text: string, children: ReactNode}) {
    return <Tooltip delay={350} closeDelay={60}>
        {children}
        <Tooltip.Content className="console-tip" offset={7}>{text}</Tooltip.Content>
    </Tooltip>
}
