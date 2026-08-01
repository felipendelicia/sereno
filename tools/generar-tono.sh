#!/usr/bin/env bash
# Sintetiza app/src/main/res/raw/sereno_alarma.ogg: el tono de alarma propio de Sereno.
#
# Patron: 2 pitidos de 150 ms separados por 100 ms, y despues 600 ms de silencio.
# El ciclo dura 1.000 s exacto y el archivo dura 4.000 s exactos = 4 ciclos enteros.
# Que el periodo del patron DIVIDA la duracion del archivo es lo que hace que
# MediaPlayer.setLooping(true) no meta ningun hueco: el silencio con el que termina el
# archivo mide exactamente lo mismo (600 ms) que los silencios internos, asi que al
# volver al principio el ritmo no cambia y el empalme es inaudible.
#
# Cada pitido tiene una rampa de 8 ms de subida y 8 ms de bajada. Sin esa rampa el corte
# seco de la onda produce un "click" audible en cada pitido.
#
# Portadora: 2000 Hz (fundamental) + 4000 Hz al 22 % (le da el timbre "digital" de
# despertador y ayuda a que se escuche en el altavoz chico del telefono). 2000 * 4.0 y
# 4000 * 4.0 son enteros de ciclos, asi que la fase tambien empalma en el loop.
set -euo pipefail

RAIZ="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
DESTINO="$RAIZ/app/src/main/res/raw/sereno_alarma.ogg"
mkdir -p "$(dirname "$DESTINO")"

# ld(0) = tiempo dentro del ciclo de 1 s
# ld(1) = tiempo dentro del pitido actual, o -1 si estamos en silencio
# ld(2) = envolvente (0..1) con las rampas de 8 ms
EXPR='st(0,mod(t,1)); st(1, if(lt(ld(0),0.15), ld(0), if(between(ld(0),0.25,0.40), ld(0)-0.25, -1))); st(2, if(gte(ld(1),0), max(0, min(1, min(ld(1)/0.008, (0.15-ld(1))/0.008))), 0)); 0.92*ld(2)*(0.78*sin(2*PI*2000*t)+0.22*sin(2*PI*4000*t))'

/usr/bin/ffmpeg -hide_banner -y \
  -f lavfi -i "aevalsrc=exprs='$EXPR':s=44100:d=4" \
  -c:a libvorbis -q:a 6 -ac 1 -ar 44100 \
  "$DESTINO"

echo "--- ffprobe ---"
/usr/bin/ffprobe -v error \
  -show_entries stream=codec_name,sample_rate,channels,duration_ts \
  -show_entries format=duration,format_name \
  -of default=noprint_wrappers=1 "$DESTINO"
