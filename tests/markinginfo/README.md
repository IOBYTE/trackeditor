# Info on OpenStreetMap's markings

`MarkingInfoCheck` checks a right-click in the 2D view on one of OpenStreetMap's
markings, the lines painted on the ground (View > Show OpenStreetMap markings): the
menu's Marking info, as the other OpenStreetMap things shown have. It drives the
editor on the checker's oval, put on the earth, with a download of three markings
beside it, and fails when:

- the menu has no Marking info on a line, on the side of a ring that closes it, or in
  a ring (a grid box);
- there's a menu away from them, or with the markings not shown;
- the info isn't the marking's under the pointer: its way, name, colour, whether it's
  chequered, its length or size, or its tags.

It needs a screen (without one it says so and passes), and no network. The editor's
preferences are kept in memory, as `tests/exportoffer` has them, so yours aren't
read or changed.

    tests/markinginfo/run.sh trackeditor.jar tests/check/cases/clean-csr/oval/oval.xml
