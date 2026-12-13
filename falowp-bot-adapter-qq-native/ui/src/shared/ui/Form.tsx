import {Button, Spinner} from '@heroui/react'
import {CircleAlert} from 'lucide-react'
import {createContext, useContext, useState, type ComponentProps} from 'react'

const InvalidField = createContext('')

/**
 * 由页面展示校验信息，保留表单的回车提交和必填语义
 */
export function Form({onSubmit, children, ...props}: ComponentProps<'form'>) {
    const [invalid, setInvalid] = useState('')
    return <form {...props} noValidate onChange={event => {
        if (event.target instanceof HTMLInputElement || event.target instanceof HTMLTextAreaElement) {
            if (event.target.name === invalid) setInvalid('')
        }
    }} onSubmit={event => {
        event.preventDefault()
        const fields = event.currentTarget.querySelectorAll<HTMLInputElement | HTMLTextAreaElement>(
            'input[required], textarea[required], input[data-required]'
        )
        for (const field of fields) {
            if (field.disabled) continue
            const empty = field.name === 'password' ? !field.value : !field.value.trim()
            if (field.validity.valueMissing || empty) {
                setInvalid(field.name)
                const target = field.type === 'hidden' ? field.parentElement?.querySelector('button') : field
                target?.focus()
                return
            }
        }
        setInvalid('')
        onSubmit?.(event)
    }}>
        <InvalidField.Provider value={invalid}>{children}</InvalidField.Provider>
    </form>
}

export function FieldError({name, message}: {name: string, message: string}) {
    return useContext(InvalidField) === name
        ? <span role="alert" className="form-feedback"><CircleAlert/>{message}</span> : null
}

type FormActionsProps = {
    cancel: () => void, cancelLabel?: string, submit?: string, busy?: boolean, danger?: boolean, disabled?: boolean
}

export function FormActions({cancel, cancelLabel = '取消', submit, busy, danger, disabled}: FormActionsProps) {
    return <div className="actions">
        <Button type="button" variant="ghost" isDisabled={busy} onPress={cancel}>{cancelLabel}</Button>
        {submit && <Button type="submit" variant={danger ? 'danger' : 'primary'} isDisabled={busy || disabled}>
            {busy && <Spinner size="sm"/>}{submit}
        </Button>}
    </div>
}
