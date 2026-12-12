export const themes: ReadonlyArray<{id:string;name:string;title:string;wish:string;images:string[]}>;
export function icon(theme:typeof themes[number]):string;
export function showGreeting(canvas:HTMLCanvasElement,id:string,title:string|undefined,wish:string|undefined,
  simple:boolean,play:boolean,bar:HTMLElement|null):()=>void;
