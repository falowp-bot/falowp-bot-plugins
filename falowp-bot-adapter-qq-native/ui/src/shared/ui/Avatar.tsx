import {useState} from 'react'

export function Avatar({id, name, group = false}: {id: string, name: string, group?: boolean}) {
    const [failed, setFailed] = useState<string>()
    const src = group ? `https://p.qlogo.cn/gh/${id}/${id}/100` : `https://q1.qlogo.cn/g?b=qq&nk=${id}&s=100`
    return <span className="avatar" data-tone={Number(id.slice(-2)) % 6} aria-hidden="true">
        {failed === src || !/^[1-9]\d*$/.test(id) ? Array.from(name)[0] || '#' :
            <img src={src} alt="" loading="lazy" decoding="async" referrerPolicy="no-referrer" onError={() => setFailed(src)}/>}
    </span>
}
