import DOMPurify from 'dompurify'

// Note HTML will later come back from OneDrive, so card previews always render it sanitised.
export const cleanHtml = (html) => DOMPurify.sanitize(html, { FORBID_TAGS: ['style', 'img', 'iframe'], FORBID_ATTR: ['style'] })
