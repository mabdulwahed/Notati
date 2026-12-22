// One Graph client for the whole app: sync and on-demand attachment downloads share it.
import { createGraph } from './graph.js'
import { getToken } from './auth.js'

export const graph = createGraph(getToken)
