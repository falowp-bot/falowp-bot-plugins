import {Button} from '@heroui/react'
import type {ComponentProps} from 'react'
import {Tip} from './Tip'

type IconButtonProps = Omit<ComponentProps<typeof Button>, 'isIconOnly' | 'type'> & {
    'aria-label': string, tip?: string
}

export function IconButton({tip, ...props}: IconButtonProps) {
    return <Tip text={tip ?? props['aria-label']}>
        <Button type="button" variant="ghost" isIconOnly {...props}/>
    </Tip>
}
