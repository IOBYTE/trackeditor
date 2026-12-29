# The import command's DGT sign-in

`DgtLoginCheck` checks how the import command (`utils.OsmTrackImport`) signs in to
Portugal's DGT data centre, whose LIDAR terrain needs a free account
(`OsmTrackImport.DgtLogin`, the command's `Dgt.login`). The command signs in with
the account saved on this computer when there is one (the editor's sign-in saves
it when asked, `utils.SavedLogin`), else asks for it on the terminal, the password
unseen, and offers to save it the same way. Without a terminal it can only use a
saved account.

The check stands in for the terminal: it answers what it's asked with lines and
passwords given beforehand. It looks for the saved account in a preferences node
no computer has, so none is saved. It fails when:

- with no terminal and nothing saved, it gives an account, or doesn't say how to
  get one (sign in once in the editor and save it, or run where it can ask);
- on a terminal, it doesn't give the e-mail and password typed (the e-mail
  trimmed), or doesn't ask for the e-mail and then the password (the password
  asked for unseen), or doesn't say where to make an account and where the
  password goes;
- it asks whether to save the account where it can't be saved, or doesn't ask
  where it can be (`SavedLogin.available`); the check always answers no, so
  nothing is saved;
- when the DGT refused the account, it doesn't say why, or doesn't ask again;
- with no e-mail typed, no password typed, or the input at its end, it gives an
  account;
- looking for a saved account made the preferences node (it mustn't write to the
  preferences of a computer that has none, a CI computer's say).

`KeyLoginCheck` checks the same way how the command asks for the free key an image
source needs (`OsmTrackImport.KeyLogin`, the command's `Imagery.Key.asker`:
Finland's NLS orthophotos need one). It uses the key saved on this computer when
there is one (the editor saves it when asked), else asks for it on the terminal,
unseen, and offers to save it the same way. It fails when:

- with no terminal and nothing saved, it gives a key, or doesn't say how to get one
  (give it once in the editor and save it, or run where it can ask);
- on a terminal, it doesn't give the key typed (trimmed), or doesn't ask for it, or
  doesn't say where to make one and where the key goes;
- it asks whether to save the key where it can't be saved, or doesn't ask where it
  can be; the check always answers no, so nothing is saved;
- when the key was refused, it doesn't say why, or doesn't ask again;
- with no key typed, or the input at its end, it gives a key;
- looking for a saved key made the preferences node.

    tests/dgtlogin/run.sh path/to/trackeditor.jar

It needs no screen and no network, and it signs in nowhere. Each check prints a line
for each of its checks (`ok` or `FAILED`), then `ok` or `FAILED n`. It exits 0 when
every check passes, 1 when one fails, and 2 when it can't run.
