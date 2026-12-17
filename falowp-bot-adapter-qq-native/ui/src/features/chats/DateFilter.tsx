import {Button, Calendar, Popover, type DateValue} from '@heroui/react'
import {parseDate} from '@internationalized/date'
import {CalendarDays} from 'lucide-react'
import {useState} from 'react'
import {useSystemTime} from '../../shared/time'

export function DateFilter({date, change}: {date: DateValue | null, change: (date: DateValue | null) => void}) {
    const {today} = useSystemTime()
    const current = parseDate(today())
    const [open, setOpen] = useState(false)
    function choose(value: DateValue | null) {
        change(value)
        setOpen(false)
    }
    return <Popover isOpen={open} onOpenChange={setOpen}>
        <Button variant="ghost" size="sm" className="date-filter" aria-label="按日期查找">
            <CalendarDays/>{date?.toString() ?? '日期'}
        </Button>
        <Popover.Content placement="bottom start" className="date-popover">
            <Popover.Dialog aria-label="按日期查找">
                <Calendar<DateValue> aria-label="消息日期" defaultFocusedValue={date ?? current} value={date} onChange={choose}>
                    <Calendar.Header>
                        <Calendar.NavButton slot="previous"/><Calendar.Heading/><Calendar.NavButton slot="next"/>
                    </Calendar.Header>
                    <Calendar.Grid>
                        <Calendar.GridHeader>{day => <Calendar.HeaderCell>{day}</Calendar.HeaderCell>}</Calendar.GridHeader>
                        <Calendar.GridBody>{day =>
                            <Calendar.Cell date={day} className={day.compare(current) === 0 ? 'system-today' : undefined}/>
                        }</Calendar.GridBody>
                    </Calendar.Grid>
                </Calendar>
                <Button size="sm" variant="ghost" fullWidth isDisabled={!date} onPress={() => choose(null)}>清除日期</Button>
            </Popover.Dialog>
        </Popover.Content>
    </Popover>
}
