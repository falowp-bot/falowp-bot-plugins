import {Spinner} from '@heroui/react'
import {Download, FileText, ImageOff, Play, RefreshCw, Volume2, X} from 'lucide-react'
import {useEffect, useRef, useState} from 'react'
import {fetchConsole} from '../../shared/api'
import type {Kind} from '../../shared/contacts'
import {IconButton} from '../../shared/ui/IconButton'
import {type Media, type Message} from './useHistory'

export function fileSize(bytes: number) {
    if (!bytes) return ''
    if (bytes < 1024) return bytes + ' B'
    if (bytes < 1024 * 1024) return Math.ceil(bytes / 1024) + ' KB'
    return (bytes / 1024 / 1024).toFixed(1) + ' MB'
}

type Location = {accountId: string, kind: Kind, id: string}

function save(url: string, name: string) {
    const link = document.createElement('a')
    link.download = name.replace(/[\\/\u0000-\u001f\u202a-\u202e]/g, '_')
    link.href = url
    link.click()
}

function Lightbox({url, name, close}: {url: string, name: string, close: () => void}) {
    const dialog = useRef<HTMLDialogElement>(null)
    useEffect(() => {
        const element = dialog.current!
        element.showModal()
        return () => element.close()
    }, [])
    return <dialog ref={dialog} className="lightbox" aria-label="查看图片" onCancel={close}
                   onClick={event => { if (event.currentTarget === event.target) close() }}>
        <img src={url} alt={name}/>
        <div className="row">
            <IconButton onPress={() => save(url, name)} aria-label="保存图片"><Download/></IconButton>
            <IconButton onPress={close} aria-label="关闭预览"><X/></IconButton>
        </div>
    </dialog>
}

/**
 * 仅在媒体可见或用户主动请求时拉取数据，切换会话时释放本地地址
 */
function MediaPart({accountId, kind, id, message, media}: Location & {message: string, media: Media}) {
    const {index, type, size, duration, width, height} = media
    const name = media.name || {image: '图片', video: '视频.mp4', voice: '语音.wav', file: '文件'}[type]
    const [load, setLoad] = useState(false)
    const [url, setUrl] = useState('')
    const [failed, setFailed] = useState(false)
    const [expanded, setExpanded] = useState(false)
    const [unsupported, setUnsupported] = useState(false)
    const container = useRef<HTMLDivElement>(null)

    useEffect(() => {
        if (type !== 'image' || expanded) return
        const observer = new IntersectionObserver(([entry]) => setLoad(entry.isIntersecting), {rootMargin: '160px'})
        observer.observe(container.current!)
        return () => observer.disconnect()
    }, [type, expanded])

    useEffect(() => {
        if (!load) return
        const controller = new AbortController()
        const {signal} = controller
        let objectUrl = ''
        function fail() {
            if (signal.aborted) return
            setFailed(true)
            setLoad(false)
        }
        async function fetchMedia() {
            try {
                const response = await fetchConsole('api/chats/media', {kind, id, message, index, type}, signal, accountId)
                const blob = await response.blob()
                if (signal.aborted) return
                if (!blob.size || (type !== 'file' && !blob.type.startsWith((type === 'voice' ? 'audio' : type) + '/'))) {
                    return fail()
                }
                objectUrl = URL.createObjectURL(blob)
                if (type === 'file') {
                    save(objectUrl, name)
                    const download = objectUrl
                    window.setTimeout(() => URL.revokeObjectURL(download), 30000)
                    objectUrl = ''
                    setLoad(false)
                } else setUrl(objectUrl)
            } catch {
                fail()
            }
        }
        void fetchMedia()
        return () => {
            controller.abort()
            if (objectUrl) URL.revokeObjectURL(objectUrl)
            setUrl('')
        }
    }, [load, accountId, kind, id, message, index, type, name])

    const trigger = () => {
        setFailed(false)
        setLoad(true)
    }
    const busy = load && !url
    const label = type === 'voice' ? '播放语音' : type === 'video' ? '播放视频' : '下载文件'
    const detail = [duration > 0 && duration + ' 秒', fileSize(size)].filter(Boolean).join(' · ')
    const ratio = width > 0 && height > 0 ? width / height : 1.5
    return <div className={'media-part ' + type} ref={container}>
        {failed ? <button className="media-action" onClick={trigger}>
            {type === 'image' && <ImageOff/>}加载失败，点击重试<RefreshCw/>
        </button> : type === 'image' ?
            <button className="picture" aria-label="查看大图" disabled={!url} onClick={() => setExpanded(true)}
                    style={{width: Math.min(width || 240, 286, 290 * ratio), aspectRatio: ratio}}>
                {url ? <img src={url} alt="聊天图片" onError={() => { setFailed(true); setLoad(false) }}/> : <Spinner size="sm"/>}
            </button> : type === 'file' ?
            <button className="media-action file-action" onClick={trigger} disabled={busy}>
                <FileText/><span>{name}<small>{fileSize(size)}</small></span>{busy ? <Spinner size="sm"/> : <Download/>}
            </button> : !url ?
            <button className="media-action" onClick={trigger} disabled={busy}>
                {busy ? <Spinner size="sm"/> : type === 'video' ? <Play/> : <Volume2/>}
                <span>{busy ? '加载中…' : label}<small>{detail}</small></span>
            </button> : unsupported ?
            <button className="media-action" onClick={() => save(url, type === 'voice' ? '语音.wav' : name)}>
                无法播放，下载查看<Download/>
            </button> : type === 'voice'
                ? <audio controls autoPlay preload="metadata" src={url} onError={() => setUnsupported(true)}/>
                : <video controls playsInline autoPlay preload="metadata" src={url} onError={() => setUnsupported(true)}/>}
        {expanded && url && <Lightbox url={url} name={name} close={() => setExpanded(false)}/>}
    </div>
}

export function MessageBody({message, ...location}: Location & {message: Message}) {
    if (!message.parts?.length) return <div className="bubble" dir="auto">{message.text || '[其他消息]'}</div>
    return <div className="message-body">
        {message.parts.map((part, index) => part.type === 'text'
            ? <span key={index} className="bubble" dir="auto">{part.text}</span>
            : <MediaPart key={part.type + part.index} {...location} message={message.id} media={part}/>)}
    </div>
}
