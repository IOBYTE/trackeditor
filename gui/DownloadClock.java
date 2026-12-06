package gui;

import java.util.Locale;
import java.util.function.Consumer;

import javax.swing.SwingUtilities;
import javax.swing.Timer;

/**
 * Shows what a download is doing with the seconds it's taken, every second, and
 * how long it's waiting for a busy service (HTTP 429, utils.geo.Web.busySeconds).
 * Made, started and stopped on the event thread; doing can be told from any.
 */
public class DownloadClock
{
	private final Consumer<String>	show;
	private final Timer				timer;
	private volatile String			doing;
	private long					started;

	/** @param show shows a line of text (a status label's setText, say) */
	public DownloadClock(Consumer<String> show)
	{
		this.show = show;
		timer = new Timer(1000, e -> tick());
	}

	/** starts the clock, showing what the download's doing */
	public void start(String what)
	{
		doing = what;
		started = System.currentTimeMillis();
		timer.start();
		tick();
	}

	/** what the download's doing now (its progress, say): shown at once, from any thread */
	public void doing(String what)
	{
		doing = what;
		SwingUtilities.invokeLater(this::tick);
	}

	/** stops the clock: nothing more is shown. @return the seconds the download took */
	public long stop()
	{
		timer.stop();
		return (System.currentTimeMillis() - started + 500) / 1000;
	}

	private void tick()
	{
		if (!timer.isRunning() || doing == null)
			return;
		int busy = utils.geo.Web.busySeconds();
		show.accept(String.format(Locale.US, "%s (%d s)", doing, (System.currentTimeMillis() - started) / 1000)
			+ (busy > 0 ? String.format(Locale.US, ", the service says too many requests: asking again in %d s", busy)
				+ (utils.geo.Web.lastBusy().isEmpty() ? "" : " (" + utils.geo.Web.lastBusy() + ")") : ""));
	}
}
