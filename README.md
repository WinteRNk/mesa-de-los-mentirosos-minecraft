# La Mesa de los Mentirosos 2.0.7

[Descargar JAR para Paper](downloads/MesaDeLosMentirosos-Paper-26.2-2.0.7.jar?raw=true)

Juego de cartas y faroles para dos a cuatro personas. Se puede jugar desde la mesa o abrir la mano en un menú de inventario.

## Instalar y jugar

1. Usa Paper 26.2 (build 135) con Java 25. No hacen falta mods del cliente.
2. Con el servidor detenido, coloca `MesaDeLosMentirosos-Paper-26.2-2.0.7.jar` en `plugins/`. Si actualizas, reemplaza el JAR anterior sin borrar la carpeta de datos.
3. Como operador, mira hacia un espacio libre de 5 × 5 y ejecuta `/mentirosos crear`. Los jugadores se unen con clic derecho. Usa `/mentirosos` para abrir la mano. Se puede jugar de una a tres cartas por turno.

**Arte opcional:** sin un paquete de recursos para las cartas, pueden verse como papel normal. Es un cambio visual; no hace falta para jugar.

## Compilar

Con JDK 25 y Maven, ejecuta `mvn clean package`. Paper proporciona las dependencias de ejecución. El JAR se genera en `target/`.

## Verificación

13 pruebas del motor y 37 zonas de clic comprobadas en Paper con jugadores simulados. Falta comprobar la privacidad de las manos entre dos clientes reales.

Proyecto independiente de Winter’s Lab.
