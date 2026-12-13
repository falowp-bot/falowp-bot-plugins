import {Modal} from '@heroui/react'
import {CircleHelp, ArrowLeft, Check, ChevronRight, X, type LucideIcon} from 'lucide-react'
import {type ComponentProps, createContext, useContext, type ReactNode} from 'react'
import {IconButton} from './IconButton'
import './panel-dialog.css'

export const CloseMenu = createContext<(() => void) | null>(null)

export type MenuIcon = {icon: LucideIcon, tone?: 'blue' | 'violet' | 'green' | 'orange'}

function Symbol({icon: Icon, tone = 'blue'}: MenuIcon) {
    return <span className={'menu-symbol ' + tone}><Icon/></span>
}

/**
 * 各级菜单共用一个对话框层级，返回上一级和关闭整个菜单分别处理
 */
export function PanelDialog({title, caption, icon, tone, children, close, back, busy, wide}: MenuIcon & {
    title: string, caption?: string, children: ReactNode, close: () => void, back?: () => void,
    busy?: boolean, wide?: boolean
}) {
    const dismiss = useContext(CloseMenu) ?? close
    return <Modal.Backdrop isOpen isDismissable={!busy} isKeyboardDismissDisabled={busy}
        onOpenChange={open => { if (!open && !busy) (back ?? close)() }}>
        <Modal.Container placement="center">
            <Modal.Dialog className={'panel-dialog' + (wide ? ' wide' : '')}>
                <Modal.Header className="panel-dialog-heading">
                    {back ? <IconButton size="sm" aria-label="返回上一级" isDisabled={busy} onPress={back}>
                        <ArrowLeft/>
                    </IconButton> : <Symbol icon={icon} tone={tone}/>}
                    <div>
                        <Modal.Heading>{title}</Modal.Heading>
                        {caption && <small>{caption}</small>}
                    </div>
                    <IconButton size="sm" aria-label="关闭菜单" isDisabled={busy} onPress={dismiss}><X/></IconButton>
                </Modal.Header>
                <Modal.Body className="panel-dialog-body">{children}</Modal.Body>
            </Modal.Dialog>
        </Modal.Container>
    </Modal.Backdrop>
}

export function MenuGroup({title, children}: {title: string, children: ReactNode}) {
    return <section className="menu-group"><h3>{title}</h3><div>{children}</div></section>
}

export function MenuRow({title, detail, icon, tone, open}: MenuIcon & {
    title: string, detail?: string, open: () => void
}) {
    return <button type="button" className="menu-row" aria-label={title} onClick={open}>
        <Symbol icon={icon} tone={tone}/>
        <span><strong>{title}</strong>{detail && <small>{detail}</small>}</span>
        <ChevronRight/>
    </button>
}

export function MenuNote({children}: {children: ReactNode}) {
    return children ? <div className="menu-note" role="status"><Check/>{children}</div> : null
}

export function EmptyMenu({icon, title}: {icon: LucideIcon, title: string}) {
    return <div className="empty-menu"><Symbol icon={icon}/>{title}</div>
}

export function Dialog({icon = CircleHelp, children, ...props}: Omit<ComponentProps<typeof PanelDialog>, 'icon'> & Partial<MenuIcon>) {
    return <PanelDialog icon={icon} {...props}><div className="dialog">{children}</div></PanelDialog>
}
