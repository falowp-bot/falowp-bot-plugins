import {Search, X} from 'lucide-react'
import {useRef} from 'react'
import {IconButton} from './IconButton'

export function SearchBox({value, change, label, shortcut, autoFocus}: {
    value: string, change: (text: string) => void, label: string, shortcut?: boolean, autoFocus?: boolean
}) {
    const input = useRef<HTMLInputElement>(null)
    return <div className="search"><Search/>
        <input ref={input} autoFocus={autoFocus} type="search" placeholder={label} aria-label={label} value={value}
               onChange={event => change(event.target.value)}/>
        {value ? <IconButton size="sm" aria-label="清空搜索"
            onPress={() => { change(''); input.current?.focus() }}><X/></IconButton>
            : shortcut && <kbd>{/Mac/.test(navigator.platform) ? '⌘ K' : 'Ctrl K'}</kbd>}
    </div>
}
