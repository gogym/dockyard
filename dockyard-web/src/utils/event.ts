type EventCallback = (event: Event) => void;

export function addEventListen(
  target: Window | HTMLElement | Document,
  event: string,
  handler: EventCallback,
  options?: boolean | AddEventListenerOptions
) {
  if (target && target.addEventListener) {
    target.addEventListener(event, handler, options);
  }
}

export function removeEventListen(
  target: Window | HTMLElement | Document,
  event: string,
  handler: EventCallback,
  options?: boolean | EventListenerOptions
) {
  if (target && target.removeEventListener) {
    target.removeEventListener(event, handler, options);
  }
}
