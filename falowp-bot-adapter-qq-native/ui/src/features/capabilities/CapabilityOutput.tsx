import {Button} from '@heroui/react'
import {Check, ChevronLeft, ChevronRight} from 'lucide-react'
import {useEffect, useRef, useState} from 'react'
import type {Schema} from '../../shared/capabilityCatalog'
import {CopyButton} from '../../shared/ui/CopyButton'
import {IconButton} from '../../shared/ui/IconButton'
import {format} from './CapabilityInput'

const types: Record<string, string> = {
    string: '文本', boolean: '布尔值', integer: '整数', number: '数值', array: '数组', object: '对象', null: '空值',
}

function typeOf(schema: Schema) {
    return [schema.type].flat().map(type => type ? types[type] ?? type : '任意类型').join(' / ')
}

function Preview({schema}: {schema: Schema}) {
    const fields = Object.entries(schema.properties ?? schema.items?.properties ?? {})
    const [expanded, setExpanded] = useState(false)
    if (!fields.length) return <small>返回类型 · {typeOf(schema)}</small>
    return <>
        <div className="spread"><strong>返回字段</strong><small>{typeOf(schema)} · {fields.length} 个字段</small></div>
        <dl className="schema-list">
            {(expanded ? fields : fields.slice(0, 5)).map(([key, field]) =>
                <div key={key}>
                    <dt><code>{key}</code><span className="tag">{typeOf(field)}</span></dt>
                    {field.description && field.description !== key && <dd>{field.description}</dd>}
                </div>)}
        </dl>
        {fields.length > 5 && <Button variant="ghost" size="sm" onPress={() => setExpanded(!expanded)}>
            {expanded ? '收起' : '查看其余 ' + (fields.length - 5) + ' 个字段'}
        </Button>}
    </>
}

function record(value: unknown): value is Record<string, unknown> {
    return !!value && typeof value === 'object' && !Array.isArray(value)
}

function cell(value: unknown) {
    if (typeof value === 'boolean') return value ? '是' : '否'
    if (typeof value === 'string') return value || '""'
    return JSON.stringify(value) ?? '—'
}

function Records({rows}: {rows: Record<string, unknown>[]}) {
    const [page, setPage] = useState(0)
    const size = 15
    const visible = rows.slice(page * size, (page + 1) * size)
    const keys = [...new Set(visible.flatMap(row => Object.keys(row)))]
    return <>
        <div className="table-wrap">
            <table>
                <thead><tr>{keys.map(key => <th key={key}>{key}</th>)}</tr></thead>
                <tbody>{visible.map((row, index) => <tr key={index}>
                    {keys.map(key => <td key={key}>{Object.hasOwn(row, key) ? cell(row[key]) : '—'}</td>)}
                </tr>)}</tbody>
            </table>
        </div>
        <div className="actions">
            <small>{page * size + 1} – {page * size + visible.length} / {rows.length} 条</small>
            {rows.length > size && <>
                <IconButton size="sm" aria-label="上一页" isDisabled={!page}
                        onPress={() => setPage(page - 1)}><ChevronLeft/></IconButton>
                <IconButton size="sm" aria-label="下一页" isDisabled={(page + 1) * size >= rows.length}
                        onPress={() => setPage(page + 1)}><ChevronRight/></IconButton>
            </>}
        </div>
    </>
}

type Result = {value: unknown, elapsed: number}

function Response({result}: {result: Result}) {
    const [json, setJson] = useState(false)
    const {value, elapsed} = result
    const rows = Array.isArray(value) && value.length && value.every(record) ? value : null
    const fields = record(value) ? Object.entries(value) : []
    const content = format(value)
    return <>
        <div className="spread">
            <strong role="status"><Check/>执行成功<small>{elapsed} ms</small></strong>
            <div className="row">
                {(rows || fields.length > 0) && <Button size="sm" variant="ghost"
                    onPress={() => setJson(!json)}>{json ? '查看表格' : '查看 JSON'}</Button>}
                {value != null && <CopyButton text={content}/>}
            </div>
        </div>
        {value == null ? null : json ? <pre>{content}</pre> : rows ? <Records rows={rows}/>
            : fields.length ? <dl className="response-fields">
                {fields.map(([key, v]) => <div key={key}><dt>{key}</dt><dd>{cell(v)}</dd></div>)}
            </dl> : <pre>{content}</pre>}
    </>
}

export function CapabilityOutput({schema, result, busy}: {schema: Schema, result?: Result, busy: boolean}) {
    const output = useRef<HTMLElement>(null)
    useEffect(() => {
        if (result) output.current?.scrollIntoView({block: 'nearest'})
    }, [result])
    if (!result && !busy && schema.type === 'null') return null
    return <section className="result" ref={output}>
        {result ? <Response result={result}/> : busy ? <small role="status">等待返回结果…</small> : <Preview schema={schema}/>}
    </section>
}
