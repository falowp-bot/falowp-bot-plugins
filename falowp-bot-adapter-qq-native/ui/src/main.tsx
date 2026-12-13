import {I18nProvider} from '@heroui/react'
import {createRoot} from 'react-dom/client'
import {App} from './app/App'
import './shared/ui/base.css'
import './shared/ui/controls.css'

createRoot(document.getElementById('root')!).render(<I18nProvider locale="zh-CN"><App/></I18nProvider>)
