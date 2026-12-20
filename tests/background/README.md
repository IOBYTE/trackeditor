# A JPEG background's scale and place

`BackgroundImageCheck` checks that a JPEG background image keeps its scale and
where its top left corner is in itself (`utils.BackgroundImageInfo`, written when
the project is saved, read when the image is chosen in Properties > Image or with
the tool bar's background image button): written, read back, written again only
when the values change, replaced, the picture byte for byte as it was once the
comment is taken out, and the corner carried over to another georeference's frame
(none when that frame is turned another way). It makes its own small images in a
temporary folder.

    javac -d classes -cp path/to/editor-classes tests/background/BackgroundImageCheck.java
    java -cp classes:path/to/editor-classes utils.BackgroundImageCheck

The comment is a JPEG COM segment after the image's own headers:

    trackeditor background image: scale=0.25 left=-120.5 top=340.25 latitude=30.1328 longitude=-97.6411 heading=12.5 (...)

scale is m a pixel, left and top the corner in the editor's frame (m), and the
georeference is the track's, when it has one.
