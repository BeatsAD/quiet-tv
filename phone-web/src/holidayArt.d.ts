export const themes: ReadonlyArray<{id:string;name:string;title:string;wish:string;images:string[]}>;
export function icon(theme:typeof themes[number]):string;
export type GreetingPlacement={x:number;y:number;scale:number};
export function showGreeting(canvas:HTMLCanvasElement,id:string,title:string|undefined,wish:string|undefined,
  simple:boolean,play:boolean,bar:HTMLElement|null,placement:GreetingPlacement):()=>void;
