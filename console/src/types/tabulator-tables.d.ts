declare module 'tabulator-tables' {
  export class TabulatorFull {
    constructor(element: HTMLElement, options: unknown);
    destroy(): void;
    replaceData(data: Record<string, unknown>[]): void;
  }
}
