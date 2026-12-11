import { use } from 'echarts/core'
import { BarChart, HeatmapChart, LineChart, PieChart } from 'echarts/charts'
import {
  CalendarComponent, GraphicComponent, GridComponent, LegendComponent,
  TooltipComponent, VisualMapComponent
} from 'echarts/components'
import { CanvasRenderer } from 'echarts/renderers'

use([
  BarChart, HeatmapChart, LineChart, PieChart,
  CalendarComponent, GraphicComponent, GridComponent, LegendComponent,
  TooltipComponent, VisualMapComponent, CanvasRenderer
])

export { init, getInstanceByDom, graphic } from 'echarts/core'
