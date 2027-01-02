# HikeWithVertigo for Android: user guide

The app reads the GPX track of a hike, measures the terrain around the path and points out the sections
that may be hard if you have a fear of heights.

> **It helps you prepare an outing, it does not guarantee your safety.** It does not see the width of the
> path, vegetation, snow or small ledges. Detecting nothing does not mean that there is no danger.

## Open a hike

- Touch **Choose a GPX file**, or **Try the example** to discover the app.
- From another app (browser, mail, files), open or share the GPX file, then choose HikeWithVertigo.

<p class="screens">
<img src="../images/en/home.webp" width="240" alt="Home screen: choose a GPX file or try the example">
<img src="../images/en/map.webp" width="240" alt="The route once open: 3D map, profile and summary">
</p>

If part of the terrain does not arrive, the app shows an error rather than a result that is too
optimistic. Touch **Try again** when the network is better.

## Read the result

- **3D map**: one finger moves it, two fingers zoom and turn. Touch a section to get closer to it.
  To leave it, touch the cross of its label or the map beside the path: the view does not move.
- **Buttons to the left of the map**: the compass turns north up, **2D** shows the route from above and **3D** the
  terrain, **+** and **−** zoom.
- **Equipment**: bridges, ladders, cables, hand supports and via ferratas known to OpenStreetMap are drawn in 3D on
  the path. They are symbols, enlarged from afar to stay visible: the real equipment may be different.
- **Layers**: choose the base map (IGN map, Photo, OpenStreetMap) and show the contour lines.
- **Trees and rocks**: up close, the map shows conifers, broadleaved trees, bushes and rocks, from IGN data. This is
  approximate scenery, which may hide the drop or miss a recent felling: it changes nothing in the scores. To remove it,
  touch **Layers**, then **Trees and rocks**.
- **Profile**: slide your finger along it to find a point on the map.
- **Details**: with the phone upright, swipe the bottom block up. In landscape, they are to the left of the
  map; the arrow at the top of the panel hides them or brings them back.
- The information icon of a section explains its score, factor by factor.

<p class="screens">
<img src="../images/en/section.webp" width="240" alt="A section chosen on the map, with its label">
<img src="../images/en/layers.webp" width="240" alt="The Layers menu">
<img src="../images/en/calc.webp" width="240" alt="How the score of a section is worked out">
</p>

The four levels go from **Noticeable** to **Extreme**. "Four levels of difficulty", in the menu, describes them.

## Set your sensitivity

In the details, choose **Slightly uneasy**, **Afraid of heights** or **Very afraid**. You can also
adjust each factor, for example if only the height of the drop bothers you. The sections are
worked out again at once. While factors are changed, the map says "factors changed" under the number of
sections; **Restore settings** brings back the original ones.

<p class="screens">
<img src="../images/en/details.webp" width="240" alt="The choice of sensitivity, above the list of sections">
</p>

## See a section on foot

Choose a section on the map, then touch the green button of its label. The arrows move you forward and
backward, and one finger turns your gaze. This view may be unpleasant: leave it at any
time with **Back to the map**.

The button at the top right removes the trees and rocks, which may hide the drop.

On the Photo base map, grain is added to the ground right around you, because the aerial photo has no detail left there.
It is invented: do not rely on it to judge the terrain. Without network, distant trees are not shown.

<p class="screens">
<img src="../images/en/walk.webp" width="240" alt="A section seen at eye level">
</p>

## Leave without network

1. Open the hike at home, then touch **Offline** in the details.
2. Touch **Save this hike**.
3. Wait for **Complete: opens without network**.

You can keep several. The OpenStreetMap base map is not available offline.

<p class="screens">
<img src="../images/en/offline.webp" width="240" alt="Saving a hike to open it without network">
</p>

## Be warned while walking

1. Open the hike, then touch **Start the hike** in the details.
2. Allow the **precise** position and notifications.
3. Choose how far ahead to be warned, then start.

**Three long vibrations** announce a section. **Two short ones** mean that GPS is lost or that you
left the route. Alerts last, even with the screen off, as long as the notification of the hike is
shown.

<p class="screens">
<img src="../images/en/hike.webp" width="240" alt="Setting the alert before starting the hike">
</p>

- Turn the battery saver off: it may cut GPS.
- Stop the alerts at the end, they use battery.
- GPS can be wrong, especially near cliffs and in forests. Trust what you see first.

## Export

At the bottom of the details: annotated GPX track, picture of the map or PDF report to print. These files hold
the whole route; think about it before sharing them. Your position is never in them.

<p class="screens">
<img src="../images/en/exports.webp" width="240" alt="The three exports, at the bottom of the details">
</p>

## Update

The app looks for a new version once a day at most, when you open it, and offers it to you. Touch **Update**, then
confirm. The first time, Android also asks you to let the app install others. Your saved hikes stay.

In the menu, **Check for updates** does it at once, and **Check every day** can be turned off.

## Privacy

Your file and your position stay on the phone. Map services only receive the approximate area of the
hike and the map areas you display. GitHub, asked about updates, learns nothing about your hikes. The app has no account, advertising or audience tracking.
