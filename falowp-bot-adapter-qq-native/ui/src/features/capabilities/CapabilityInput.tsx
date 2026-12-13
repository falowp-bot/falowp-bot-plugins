import {Button} from '@heroui/react'
import {ContactRound, SearchX} from 'lucide-react'
import {useState} from 'react'
import type {Schema} from '../../shared/capabilityCatalog'
import {keyOf, nameOf, type Directory} from '../../shared/contacts'
import {ChoiceField} from '../../shared/ui/Controls'
import {Dialog} from '../../shared/ui/PanelDialog'
import {SearchBox} from '../../shared/ui/SearchBox'

export function format(value: unknown) {
    return JSON.stringify(value, null, 2)
}

function unsafeNumber(value: unknown): boolean {
    if (typeof value === 'number') return !Number.isFinite(value) || Number.isInteger(value) && !Number.isSafeInteger(value)
    return value !== null && typeof value === 'object' && Object.values(value).some(unsafeNumber)
}

export function initial(schema: Schema) {
    return format(Object.fromEntries((schema.required ?? []).map(key => {
        const field = schema.properties?.[key]
        const type = Array.isArray(field?.type) ? field.type[0] : field?.type
        const values: Record<string, unknown> = {object: {}, array: [], boolean: false, number: 0, integer: 0, string: ''}
        return [key, field?.default ?? field?.enum?.[0] ?? values[type ?? ''] ?? null]
    })))
}

function supportsForm(schema: Schema) {
    const fields = Object.values(schema.properties ?? {})
    return fields.length > 0 && schema.additionalProperties === false && fields.every(field =>
        typeof field.type === 'string' && ['string', 'integer', 'boolean', 'number'].includes(field.type)
        && (!field.enum || field.type === 'string' && field.enum.every(v => typeof v === 'string' && v !== '')))
}

type Values = Record<string, string>

function parseObject(input: string): Record<string, unknown> {
    let value
    try {
        value = JSON.parse(input)
    } catch {
        throw new Error('请输入有效的 JSON 对象。')
    }
    if (!value || Array.isArray(value) || typeof value !== 'object') throw new Error('参数必须是 JSON 对象。')
    if (unsafeNumber(value)) throw new Error('参数中有超出浏览器精度范围的数值，请按接口声明改用字符串 ID。')
    return value
}

function labelOf(key: string, field: Schema) {
    return field.description?.replace(/；可省略，不传 null$/, '') || key
}

// 仅转换可由表单完整表达的值，保留 JSON 模式下的额外字段和显式空值。
function toFields(schema: Schema, input: string): Values {
    const fields = schema.properties ?? {}
    return Object.fromEntries(Object.entries(parseObject(input)).map(([key, value]) => {
        const field = fields[key]
        if (!Object.hasOwn(fields, key) || value === '' ||
            (field.type === 'integer' ? !Number.isInteger(value) : typeof value !== field.type) ||
            (field.enum && !field.enum.includes(value))) {
            throw new Error('参数 ' + key + ' 无法用表单表示，请继续使用 JSON 或修改该值。')
        }
        return [key, String(value)]
    }))
}

function fromFields(schema: Schema, values: Values) {
    return Object.fromEntries(Object.entries(values).filter(([, value]) => value !== '').map(([key, value]) => {
        const field = schema.properties![key]
        if (field.type === 'boolean') return [key, value === 'true']
        if (field.type === 'number' || field.type === 'integer') {
            const number = Number(value)
            if (unsafeNumber(number) || !/^-?\d+(\.\d+)?$/.test(value.trim()) ||
                field.type === 'integer' && !Number.isInteger(number)) {
                throw new Error('请检查「' + labelOf(key, field) + '」的数值和精度。')
            }
            return [key, number]
        }
        return [key, value]
    }))
}

export function useParameters(schema: Schema, clear: () => void) {
    const [json, setJson] = useState(() => !supportsForm(schema))
    const [raw, setRaw] = useState(() => initial(schema))
    const [values, setValues] = useState<Values>({})
    const [warning, setWarning] = useState('')
    const fields = Object.entries(schema.properties ?? {})
    const acceptsInput = fields.length > 0 || schema.additionalProperties !== false
    function changed() {
        setWarning('')
        clear()
    }
    function switchMode(next: boolean) {
        if (next === json) return
        changed()
        try {
            if (next) setRaw(format(fromFields(schema, values)))
            else setValues(toFields(schema, raw))
            setJson(next)
        } catch (error) {
            setWarning((error as Error).message)
        }
    }
    function read() {
        const data = json ? parseObject(raw) : fromFields(schema, values)
        for (const key of schema.required ?? []) {
            if (!Object.hasOwn(data, key)) throw new Error('请填写「' + labelOf(key, schema.properties?.[key] ?? {}) + '」。')
        }
        return data
    }
    const editor = acceptsInput && <div className="parameters">
        <div className="spread">
            <strong>调用参数</strong>
            <div className="row">
                {supportsForm(schema) && <div className="switcher">
                    <Button variant="ghost" aria-pressed={!json} onPress={() => switchMode(false)}>表单</Button>
                    <Button variant="ghost" aria-pressed={json} onPress={() => switchMode(true)}>JSON</Button>
                </div>}
                <Button variant="ghost" size="sm" onPress={() => {
                    setRaw(initial(schema))
                    setValues({})
                    changed()
                }}>重置</Button>
            </div>
        </div>
        {json ? <>
            {fields.map(([key, field]) => <small key={key}>
                {key}{schema.required?.includes(key) && ' *'} · {[field.type].flat().join(' / ') || '任意类型'} {field.description}
            </small>)}
            <textarea aria-label="JSON 参数" value={raw} spellCheck={false} onChange={e => {
                setRaw(e.target.value)
                changed()
            }}/>
        </> : <div className="parameter-fields">{fields.map(([key, field]) => {
            const options = field.type === 'boolean' ? ['true', 'false'] : field.enum as string[] | undefined
            const required = schema.required?.includes(key)
            const value = Object.hasOwn(values, key) ? values[key] : ''
            function change(text: string) {
                setValues({...values, [key]: text})
                changed()
            }
            const label = labelOf(key, field)
            const caption = <span>{label}{required && <em> *</em>} <small>{key}</small></span>
            return options ? <div className="target" key={key}>{caption}
                <ChoiceField compact label={label} value={value} change={change} options={[
                    {value: '', label: required ? '请选择' : '使用默认值'},
                    ...options.map(v => ({value: String(v), label: field.type === 'boolean' ? v === 'true' ? '是' : '否' : String(v)})),
                ]}/>
            </div> : <label className="target" key={key}>{caption}
                <input value={value} autoComplete="off" placeholder={required ? '必填' : '选填'}
                    inputMode={field.type === 'integer' ? 'numeric' : 'text'} onChange={e => change(e.target.value)}/>
            </label>
        })}</div>}
        {warning && <small role="alert" className="error">{warning}</small>}
    </div>
    function load(params: Record<string, unknown>) {
        changed()
        setRaw(format(params))
        setJson(true)
    }
    return {editor, read, load}
}

export function TargetPicker({directory, source, change}: {
    directory?: Directory, source: string, change: (source: string) => void
}) {
    const [open, setOpen] = useState(false)
    const [query, setQuery] = useState('')
    const [limit, setLimit] = useState(80)
    const matches = open && directory ? Array.from(directory.peers.values()).filter(peer =>
        [peer.id, peer.name, peer.remark].some(value => value?.toLowerCase().includes(query.trim().toLowerCase()))) : []
    const selected = directory?.peers.get('groups/' + source) ?? directory?.peers.get('friends/' + source)
    return <div className="target-picker">
        <label className="target">QQ 会话目标{selected && <small>{nameOf(selected)}</small>}
            <input value={source} disabled={!directory} autoComplete="off" onChange={e => change(e.target.value)}
                   placeholder={directory ? '输入群号或好友 QQ 号' : '请先登录 QQ'}/>
        </label>
        <Button variant="outline" isDisabled={!directory} onPress={() => { setQuery(''); setLimit(80); setOpen(true) }}>
            <ContactRound/>选择
        </Button>
        {open && <Dialog icon={ContactRound} title="选择会话目标" close={() => setOpen(false)}>
            <SearchBox label="搜索群聊、好友或号码" value={query} change={setQuery}/>
            <div className="target-list">
                {matches.slice(0, limit).map(peer => <button key={keyOf(peer)} onClick={() => {
                    change(peer.id)
                    setOpen(false)
                }}><span className="tag">{peer.kind === 'groups' ? '群聊' : '好友'}</span>
                    <strong>{nameOf(peer)}</strong><small>{peer.id}</small></button>)}
                {!matches.length && <p className="center"><SearchX/>未找到联系人</p>}
                {matches.length > limit && <Button variant="ghost" onPress={() => setLimit(limit + 80)}>
                    显示更多（剩余 {matches.length - limit} 项）
                </Button>}
            </div>
        </Dialog>}
    </div>
}
