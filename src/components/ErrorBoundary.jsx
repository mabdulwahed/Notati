import { Component } from 'react'

// Catches render errors so a bad note or unexpected UI error shows a recoverable message instead of a blank screen.
export default class ErrorBoundary extends Component {
  state = { error: null }

  static getDerivedStateFromError(error) {
    return { error }
  }

  componentDidCatch(error, info) {
    console.error('UI error boundary caught:', error, info)
  }

  render() {
    if (!this.state.error) return this.props.children
    const lang = document.documentElement.lang === 'en' ? 'en' : 'ar'
    const isAr = lang === 'ar'
    const title = this.props.title || (isAr ? 'حدث خطأ غير متوقع' : 'Something went wrong')
    const retry = this.props.retryLabel || (isAr ? 'إعادة المحاولة' : 'Try again')
    const reload = isAr ? 'إعادة تحميل التطبيق' : 'Reload app'
    return (
      <div className="error-boundary" role="alert">
        <h2>{title}</h2>
        <p>{String(this.state.error?.message || this.state.error)}</p>
        <div className="error-actions">
          <button type="button" className="filled-btn" onClick={() => this.setState({ error: null })}>{retry}</button>
          <button type="button" className="text-btn" onClick={() => location.reload()}>{reload}</button>
        </div>
      </div>
    )
  }
}
