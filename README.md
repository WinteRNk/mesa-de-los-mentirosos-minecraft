# La Mesa de los Mentirosos 2.0.8

Plugin de cartas y faroles para **2–4 jugadores**. Se juega desde una mesa física o desde el menú de la mano. No necesita mods del lado del cliente.

## Instalar y jugar

1. Descarga [el JAR 2.0.8](downloads/MesaDeLosMentirosos-Paper-26.2-2.0.8.jar?raw=true). Usa Paper 26.2 (build 135 probado) y Java 25.
2. Con el servidor detenido, pon solo el JAR en `plugins/`. Si actualizas, reemplaza la versión anterior y conserva la carpeta de datos.
3. Como operador, busca un espacio libre de 5 × 5 y ejecuta `/mentirosos crear`. Los jugadores se unen con clic derecho en un asiento; el anfitrión puede iniciar con `/mentirosos iniciar`.
4. Usa `/mentirosos` para abrir tu mano. Por turno se pueden jugar de una a tres cartas. Para salir, usa el control de tu asiento o `/mentirosos salir`.

La apariencia básica funciona sin paquete de recursos. Este ZIP no incluye un paquete opcional.

## Compilar

Con JDK 25 y Maven, ejecuta `mvn clean package`. El JAR queda en `target/`. Paper proporciona las dependencias de ejecución.

Consulta [PRUEBAS.md](PRUEBAS.md) para ver qué se verificó y qué falta probar en juego.

Proyecto independiente de Winter’s Lab.
