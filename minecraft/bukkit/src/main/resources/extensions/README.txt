Drop FlectonePlaceholderControl extension JAR files (*.jar) into this directory
and run `/fpc extensions reload` (or `/fpc reload`) to load their placeholder modules.
Inspect discovered extensions with `/fpc extensions` and `/fpc extensions info <id>`.

Each extension JAR must contain a concrete class implementing:
  org.misqzy.flectoneplaceholdercontrol.api.extension.PlaceholderExtension

Discovery supports both standard Java SPI (META-INF/services/...) and automatic
class scanning (similar to PlaceholderAPI expansions).
