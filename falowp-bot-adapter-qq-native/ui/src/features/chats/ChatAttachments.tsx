import {FileText, Film, ImagePlus, Music, Paperclip, X} from 'lucide-react'
import {useEffect, useRef, useState} from 'react'
import {fetchConsole} from '../../shared/api'
import type {Kind} from '../../shared/contacts'
import {IconButton} from '../../shared/ui/IconButton'
import {fileSize} from './ChatMedia'
import type {MediaType} from './useHistory'

export type Attachment = {file: File, type: MediaType}
export const labels = {image: '图片', video: '视频', voice: '语音', file: '文件'}
const limits = {image: 20, video: 100, voice: 10, file: 100}
const formats = {
    image: 'image/png,image/jpeg,image/gif,image/bmp',
    video: 'video/mp4',
    voice: '.wav,.ogg,.webm,.amr',
    file: '',
}

export function prepare(files: FileList, type?: MediaType): Attachment[] {
    return Array.from(files, file => {
        const inferred = /^image\/(jpeg|png|gif|bmp)$/.test(file.type) ? 'image' : file.type === 'video/mp4' ? 'video' : 'file'
        return {file, type: type ?? inferred}
    })
}

export function validate(items: Attachment[]) {
    if (items.length > 9) return '每次最多选择 9 个附件'
    for (const {type, file} of items) {
        if (!file.size) return '不能发送空文件'
        if (file.name.length > 180 || /[\\/:\u0000-\u001f\u202a-\u202e]/.test(file.name)) return '请将文件名缩短至 180 个字符以内，并移除特殊字符'
        if (file.size > limits[type] * 1024 * 1024) return labels[type] + '不能超过 ' + limits[type] + ' MB'
    }
    return ''
}

export async function upload(accountId: string, kind: Kind, id: string, {file, type}: Attachment) {
    const response = await fetchConsole('api/chats/upload', file, undefined, accountId, {
        'Content-Type': 'application/octet-stream', 'X-QQ-Kind': kind, 'X-QQ-Target': id,
        'X-QQ-Type': type, 'X-QQ-Name': encodeURIComponent(file.name),
    })
    return await response.json() as {id: string, time: string}
}

type PickerProps = {disabled: boolean, add: (items: Attachment[]) => void}
export function Picker({disabled, add}: PickerProps) {
    const input = useRef<HTMLInputElement>(null)
    const kind = useRef<MediaType>('file')
    function choose(type: MediaType) {
        kind.current = type
        input.current!.accept = formats[type]
        input.current!.click()
    }
    return <div className="picker row">
        <input type="file" multiple hidden ref={input} onChange={event => {
            if (event.target.files?.length) add(prepare(event.target.files, kind.current))
            event.target.value = ''
        }}/>
        {([['image', ImagePlus, '选择图片'], ['file', Paperclip, '选择文件'], ['video', Film, '选择 MP4 视频'],
            ['voice', Music, '选择语音文件']] as const).map(([type, Icon, label]) =>
            <IconButton key={type} tip={label + ' · 最大 ' + limits[type] + ' MB'} size="sm" className="icon" isDisabled={disabled}
                    onPress={() => choose(type)} aria-label={label}><Icon/></IconButton>)}
    </div>
}

export function AttachmentPreview({item, disabled, remove}: {item: Attachment, disabled: boolean, remove: () => void}) {
    const {type, file} = item
    const [url, setUrl] = useState('')
    useEffect(() => {
        if (type !== 'image') return
        const objectUrl = URL.createObjectURL(file)
        setUrl(objectUrl)
        return () => URL.revokeObjectURL(objectUrl)
    }, [type, file])
    return <div className="attachment row">
        {url ? <img src={url} alt="待发送图片"/> : type === 'video' ? <Film/> : type === 'voice' ? <Music/> : <FileText/>}
        <div><strong>{file.name}</strong><small>{labels[type]} · {fileSize(file.size)}</small></div>
        <IconButton size="sm" aria-label={'移除 ' + file.name} isDisabled={disabled} onPress={remove}>
            <X/>
        </IconButton>
    </div>
}
