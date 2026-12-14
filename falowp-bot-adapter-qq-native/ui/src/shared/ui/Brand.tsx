import {Moon, Sun} from 'lucide-react'
import {useEffect, useState} from 'react'
import {IconButton} from './IconButton'

export function Brand() {
    const logo = import.meta.env.BASE_URL + 'falowp-bot.svg'
    return <div className="brand"><img src={logo} width="38" height="38" alt=""/>小花落<span>QQ Native</span></div>
}

export function ThemeButton() {
    const [dark, setDark] = useState(() => {
        const choice = localStorage.getItem('qq-native-theme')
        return choice ? choice === 'dark' : matchMedia('(prefers-color-scheme: dark)').matches
    })
    useEffect(() => {
        document.documentElement.classList.toggle('dark', dark)
    }, [dark])
    return <IconButton className="icon" aria-label={dark ? '切换浅色模式' : '切换深色模式'}
                   onPress={() => {
                       localStorage.setItem('qq-native-theme', dark ? 'light' : 'dark')
                       setDark(!dark)
                   }}>
        {dark ? <Sun/> : <Moon/>}
    </IconButton>
}
