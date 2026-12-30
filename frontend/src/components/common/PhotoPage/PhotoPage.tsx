import type { ReactNode } from 'react'
import logo from '@/assets/BCID_H_rgb_pos.png'
import reverseLogo from '@/assets/gov-bc-logo-horiz.png'
import forestPhoto from '@/assets/welcome-forest.webp'
import { useTheme } from '@/context/theme/useTheme'
import './PhotoPage.scss'

type PhotoPageProps = {
  /** The login page, or a page that only says something, such as that the account has no access. */
  layout: 'landing' | 'notice'
  title: string
  subtitle?: string
  /** Text, notifications and actions, shown below the title. */
  children: ReactNode
}

/**
 * The frame of every page shown outside the signed-in layout: the government logo, a title and its
 * content, beside a photo. The photo is decorative.
 */
const PhotoPage = ({ layout, title, subtitle, children }: PhotoPageProps) => {
  const { theme } = useTheme()
  return (
    <main className={`photo-page photo-page--${layout}`} id="main-content">
      <div className="photo-page__panel">
        <img
          className="photo-page__logo"
          src={theme === 'g100' ? reverseLogo : logo}
          alt="Government of British Columbia"
        />
        <div className="photo-page__content">
          <div>
            <h1 className="photo-page__title">{title}</h1>
            {subtitle && <h2 className="photo-page__subtitle">{subtitle}</h2>}
          </div>
          {children}
        </div>
      </div>
      <div className="photo-page__photo">
        <img src={forestPhoto} alt="" />
      </div>
    </main>
  )
}

export default PhotoPage
