/** Wrapper `fetch` avec délai maximal systématique et composition d'un éventuel `AbortSignal` appelant. */
export async function fetchWithTimeout(
  input: RequestInfo | URL,
  init: RequestInit = {},
  timeoutMs = 10_000,
): Promise<Response> {
  const controller = new AbortController();
  const callerSignal = init.signal;
  if (callerSignal?.aborted) {
    controller.abort(callerSignal.reason);
  } else if (callerSignal !== undefined && callerSignal !== null) {
    const onAbort = () => { controller.abort(callerSignal.reason); };
    callerSignal.addEventListener('abort', onAbort, { once: true });
  }
  const timer = setTimeout(() => { controller.abort(new DOMException('Request timed out', 'TimeoutError')); }, timeoutMs);
  try {
    return await fetch(input, { ...init, signal: controller.signal });
  } finally {
    clearTimeout(timer);
  }
}
