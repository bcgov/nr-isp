import { Moon, Sun } from '@carbon/icons-react'
import { useTheme } from '@/context/theme/useTheme'

/** The header's switch between the light and dark themes. */
const ThemeSwitch = () => {
  const { theme, toggleTheme } = useTheme()
  const isDark = theme === 'g100'

  return (
    <button
      type="button"
      className="isp-theme-switch"
      role="switch"
      aria-label="Dark theme"
      aria-checked={isDark}
      onClick={toggleTheme}
    >
      <span className="isp-theme-switch__thumb">
        {isDark ? <Moon size={14} /> : <Sun size={14} />}
      </span>
    </button>
  )
}

export default ThemeSwitch
