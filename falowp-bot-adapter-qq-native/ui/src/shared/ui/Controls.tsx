import {Checkbox, ListBox, Select, Switch} from '@heroui/react'
import {useState, type ReactNode} from 'react'

type Choice = {value: string, label: string}
type ChoiceProps = {
    label: string, options: Choice[], name?: string, value?: string, defaultValue?: string,
    change?: (value: string) => void, compact?: boolean, hint?: string
}

/**
 * 给空字符串保留独立选项，区分“使用默认值”和显式选择 false
 */
export function ChoiceField({label, options, name, value, defaultValue, change, compact, hint}: ChoiceProps) {
    const [local, setLocal] = useState(defaultValue ?? '')
    const selected = value ?? local
    return <div className={'choice-field' + (compact ? ' compact' : '')}>
        {!compact && <span>{label}</span>}
        <Select aria-label={label} value={'v:' + selected} onChange={key => {
            if (key === null) return
            const next = String(key).slice(2)
            setLocal(next)
            change?.(next)
        }}>
            <Select.Trigger className="choice-trigger"><Select.Value/><Select.Indicator/></Select.Trigger>
            <Select.Popover className="choice-popover">
                <ListBox>{options.map(({value, label}) =>
                    <ListBox.Item key={value} id={'v:' + value} textValue={label}>
                        <span>{label}</span><ListBox.ItemIndicator/>
                    </ListBox.Item>)}</ListBox>
            </Select.Popover>
        </Select>
        {name && <input type="hidden" name={name} value={selected}/>}
        {hint && <small>{hint}</small>}
    </div>
}

type ToggleProps = {
    name?: string, checked?: boolean, initial?: boolean, change?: (checked: boolean) => void,
    children: ReactNode, hint?: string
}

export function Toggle({name, checked, initial, change, children, hint}: ToggleProps) {
    return <Switch className="setting-switch" name={name} isSelected={checked} defaultSelected={initial} onChange={change}>
        <Switch.Content>
            <span>{children}{hint && <small>{hint}</small>}</span>
            <Switch.Control><Switch.Thumb/></Switch.Control>
        </Switch.Content>
    </Switch>
}

export function Check({checked, change, children, className}: ToggleProps & {className?: string}) {
    return <Checkbox className={className} isSelected={checked} onChange={change}>
        <Checkbox.Content>
            <Checkbox.Control><Checkbox.Indicator/></Checkbox.Control>
            <span>{children}</span>
        </Checkbox.Content>
    </Checkbox>
}
