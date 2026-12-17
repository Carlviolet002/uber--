export function decision(row) {
  try {
    return typeof row.candidateDetails === 'string'
      ? JSON.parse(row.candidateDetails.replace(/("riderId"\s*:\s*)(\d{16,})/g, '$1"$2"')) || {}
      : row.candidateDetails || {}
  } catch { return {} }
}
