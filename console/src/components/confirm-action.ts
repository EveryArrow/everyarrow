export async function confirmAction(message: string, title?: string): Promise<boolean> {
  return window.confirm(title ? `${title}\n\n${message}` : message);
}
