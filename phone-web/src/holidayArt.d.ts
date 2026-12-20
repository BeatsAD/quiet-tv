export const themes: ReadonlyArray<{id:string;name:string;title:string;wish:string;still:number}>;
export function icon(theme:typeof themes[number]):string;
export type GreetingPlacement={x:number;y:number;scale:number;textOffset:number};
export function showGreeting(canvas:HTMLCanvasElement,id:string,title:string|undefined,wish:string|undefined,
  play:boolean,bar:HTMLElement|null,placement:GreetingPlacement,onError?:()=>void):()=>void;
