export interface Options {
  value: unknown;
  label: string;
}

interface NodeOptions extends Options {
  children?: NodeOptions[];
}
