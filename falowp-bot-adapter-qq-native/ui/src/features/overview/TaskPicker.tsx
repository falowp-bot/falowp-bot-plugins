import {Button, ListBox, Popover} from '@heroui/react'
import {ChevronDown} from 'lucide-react'
import {useState} from 'react'
import {titleOf, type Capability} from '../../shared/capabilityCatalog'
import {FieldError} from '../../shared/ui/Form'
import {SearchBox} from '../../shared/ui/SearchBox'

export function TaskPicker({tools, selected, select}: {
    tools: Capability[], selected: string, select: (id: string) => void
}) {
    const [open, setOpen] = useState(false)
    const [query, setQuery] = useState('')
    const current = tools.find(tool => tool.id === selected)
    const matches = tools.filter(tool => (titleOf(tool) + ' ' + tool.id).toLowerCase().includes(query.trim().toLowerCase()))
    return <div className="choice-field">
        <span>执行能力</span>
        <Popover isOpen={open} onOpenChange={value => { setOpen(value); setQuery('') }}>
            <Button variant="outline" type="button" aria-label="执行能力" className="choice-trigger">
                <span>{current ? titleOf(current) : '请选择能力'}</span><ChevronDown/>
            </Button>
            <Popover.Content className="choice-popover task-picker" placement="bottom start">
                <Popover.Dialog aria-label="选择执行能力">
                    <SearchBox label="搜索能力名称或 ID" value={query} change={setQuery} autoFocus/>
                    <ListBox aria-label="执行能力" selectionMode="single" selectedKeys={current ? [current.id] : []}
                        onAction={id => { select(String(id)); setOpen(false); setQuery('') }}
                        renderEmptyState={() => <small>没有匹配的能力</small>}>
                        {matches.map(tool => <ListBox.Item key={tool.id} id={tool.id} textValue={titleOf(tool)}>
                            <span>{titleOf(tool)}<small>{tool.id}</small></span><ListBox.ItemIndicator/>
                        </ListBox.Item>)}
                    </ListBox>
                </Popover.Dialog>
            </Popover.Content>
        </Popover>
        <input type="hidden" data-required name="capabilityId" value={current?.id ?? ''}/>
        {!current && <FieldError name="capabilityId" message="请选择执行能力"/>}
    </div>
}
