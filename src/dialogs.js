// Lightweight promise-based in-app confirm/alert dispatcher so native confirm()/alert() can be replaced cleanly.
let listener = null
let queue = []

function emit(entry) {
  if (listener) listener(entry)
  else queue.push(entry)
}

export function subscribeDialogs(fn) {
  listener = fn
  if (queue.length) {
    const pending = queue
    queue = []
    pending.forEach(fn)
  }
  return () => { if (listener === fn) listener = null }
}

export function confirmDialog(message, { danger = false, okLabel, cancelLabel, title, icon } = {}) {
  return new Promise((resolve) => {
    emit({ kind: 'confirm', message, danger, okLabel, cancelLabel, title, icon: icon || (danger ? 'trash' : undefined), resolve })
  })
}

export function alertDialog(message, { okLabel, title, icon } = {}) {
  return new Promise((resolve) => {
    emit({ kind: 'alert', message, okLabel, title, icon, resolve })
  })
}
