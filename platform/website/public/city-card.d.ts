export interface PostcardCity {
  id: string;
  name: string;
  level: number;
  residents: number;
  colorRgb?: number | null;
  specialty?: string | null;
}
export function drawCityCard(city: PostcardCity, imageUrl: string, player?: string,
  qr?: { size: number; getModule(x: number, y: number): boolean } | null): Promise<HTMLCanvasElement>;
