# What the characters can do

Read from `banana-live2d-player` 0.18.0 and the nine rigs on 2026-12-29. Rig coordinates are rig.json pixels: every canvas is 1728 x 2304, y points down. "R" is her right, on the left of the picture.

## Parameters

| Parameter | Range (rest) | Use |
|---|---|---|
| ParamAngleX, Y, Z | ±30 (0) | head turn, nod (+ is up), tilt |
| ParamBodyAngleX / Y / Z | ±15 / ±10 / ±12 (0) | body turn, bow, tilt |
| ParamBodyPosX, Y, Z | ±1 (0) | slide, rise, lean toward the viewer |
| ParamEyeLOpen, ROpen | 0..1.25 (1) | lids; the blink multiplies them |
| ParamEyeLSmile, RSmile | 0..1 (0) | smiling, closed-arc eyes |
| ParamEyeBallX, Y; DiffX, DiffY | ±1 (0) | gaze; going cross-eyed |
| ParamEyeStarry | 0..1 (0) | star highlights, in all nine rigs |
| ParamBrowLY, RY, LAngle, RAngle, LForm, RForm | ±1 (0) | brows |
| ParamMouthOpenY | 0..1 (0) | jaw |
| ParamMouthForm, MouthX | ±1 (0.25, 0) | frown to smile; sideways |
| ParamMouthFunnel, Pucker, Press, Shrug, UpperUp, LowerDown, TongueOut | 0..1 (0) | mouth shapes |
| ParamCheek | 0..1 (0.22) | blush |
| ParamCheekPuff, NoseSneer | 0..1 (0) | puffed cheeks, wrinkled nose |
| ParamArmL, ArmR | ±1 (0) | arm swing, see below |
| ParamBreath | 0..1 (0.5) | breathing |
| ParamCatEarGlow, EyeHeart, Pose, PoseB | | no rig here has the art for these |
| ParamHair*, Ahoge, CatEarBounce, SkirtSway, RibbonSway, TailSway, HeadRibbon*, HeadPendant, Bust* | about ±1.2 | physics output. `actor.finish()` adds to it to flick an ear or a tail. `bust` is off in all rigs. |

## What the player offers

- **Arms:** ParamArm only swings the whole arm 14 degrees at the shoulder. It cannot cover anything. `stage.js` bends the arm mesh at the elbow first, so hands reach the chin, chest, waist and lap. Hands have one drawn pose, so no pointing or waving fingers.
- **Tears and sweat:** none in any rig. Flustered is blush, brows, eyes and mouth.
- **`setPartState(id, { opacity })`:** shows or hides a part. Used for the copy of the forearm that is drawn in front of the body.
- **`setView({ zoom, panX, panY })`:** zoom 0.25..4, pan ±2. All framing uses it.
- **`setExternalForce`:** gravityX/Y ±1.2, impulseX/Y ±1.5. It stays until cleared. Reactions use the same input for a short push, so hair and cloth swing.
- **Hit testing:** the player has none. `hit()` finds the triangle under the finger in each deformed mesh, front to back, maps it back to the drawing, and checks the part's alpha there and that its clip mask shows it. The point and the part's role then give the region.

## Where things are

Left, top, right, bottom in rig pixels, taken from rig.json.

| |deepseek|gpt|claude|gemini|glm|grok|kimi|minimax|qwen|
|---|---|---|---|---|---|---|---|---|---|
|head and hair|383 241 1308 1277|420 272 1296 1475|391 322 1326 1456|361 243 1371 1464|456 309 1279 1411|332 228 1405 1229|398 318 1330 1328|627 364 1094 742|414 329 1286 1355|
|face|743 378 973 671|762 403 966 668|750 403 977 677|749 392 979 672|746 373 982 670|753 389 975 667|747 387 981 679|750 380 982 674|759 410 968 673|
|eyes|771 536 944 582|783 542 944 581|776 543 952 580|775 539 955 584|775 542 950 578|779 538 950 580|774 538 955 586|786 541 946 580|782 542 947 580|
|mouth|842 619 881 636|847 617 884 630|843 623 889 644|840 615 890 632|844 621 887 635|843 610 891 629|848 623 891 641|843 616 892 633|846 620 888 636|
|blush|763 559 959 625|776 560 952 620|770 567 958 624|761 562 966 629|760 563 966 627|760 548 972 630|761 557 973 632|769 562 962 627|763 559 966 626|
|ears, fins, horns|594 491 1133 634|669 266 1053 612|725 526 1012 609|677 290 1054 472|604 276 1119 491|698 543 1029 622|746 554 986 622|749 553 984 622|740 535 993 603|
|torso|694 595 1032 1080|656 589 1067 1168|730 642 1001 1106|705 595 1024 1084|702 595 1033 1091|717 595 1024 1058|704 595 1022 1173|645 595 1087 1126|727 595 1012 1028|
|arm R|492 726 766 1439|495 720 775 1376|498 753 765 1454|467 716 784 1355|475 730 760 1419|488 714 780 1406|513 719 780 1422|471 735 770 1399|454 719 790 1400|
|arm L|961 728 1213 1440|952 720 1225 1377|966 752 1223 1454|947 717 1261 1355|976 730 1262 1418|961 712 1253 1406|956 719 1218 1423|965 736 1258 1399|945 721 1247 1400|
|skirt|400 984 1306 1872|286 1047 1437 2232|381 963 1344 2065|619 1017 1105 1338|418 924 1331 1987|415 995 1318 1863|615 1032 1113 1698|699 1009 1036 1597|394 965 1307 2056|
|legs|679 1299 1030 2251|694 1207 991 2251|745 1688 976 2252|705 1157 1021 2251|691 1364 1044 2251|713 1287 1027 2251|694 1258 1038 2252|696 1292 1034 2251|661 1297 1039 2250|
|tail, wings|762 1087 1452 1650|283 695 1440 2036|none|510 1163 897 1926|919 1185 1432 1895|525 458 1209 609|none|none|none|

## How the nine differ

All have the same face, arm, eye and mouth structure, starry eyes, blush, and the expressions `listen` and `signature` (GPT's is called `poise`; the stage renames it). The table of reactions therefore works for all of them and `PACKS` in `tuning.js` is empty. Only these regions differ:

| | Ears region | Tail region | Accessories and other |
|---|---|---|---|
| deepseek | head fins | whale tail | headband, bow, apron |
| gpt | elf ears, horns | tail, body wings | tassel, knot |
| claude | ears | none | sunflower, earring, cape |
| gemini | cat ears | thin tail | comet, spark, hair buns |
| glm | cat ears | fluffy tail | sleep mask, medallion, chimes |
| grok | elf ears | none | circlet, bows, bat wings on the head, twintails |
| kimi | ears | none | headband, prism, cape |
| minimax | ears | none | cap, pin, badge, satchel |
| qwen | ears | none | cap, tassel, sash |

A region a rig lacks cannot be touched there. `stage.touch('tail')` from code still plays the face and body part of the reaction.

## Limits found in the rigs and the player

- A turned head costs far more than a straight one: 45 to 80 ms a frame against 7 ms on the test PC. About two thirds of the points came from a dozen face overlays, mostly on the same mesh. `patchDeform()` works each mesh out once (vertices identical in five test poses on each of two rigs) and `MESH.keep` halves the grid lines of large parts.
- Looking up and to the side showed a dark patch across the nose, also before this work. It is the shading for a raised chin, `face_sky`, `face_left`, `face_right` and their `_cast` copies, now hidden in every rig. Claude's have other names and she has an extra lock of hair with the same fault; all are in `MISPLACED` in `stage.js`.
- No tail has a role the player knows, so tails were stiff. `prepareRig()` gives them the `whale_tail` role.
- Where a resting arm normally hides it, the drawing beneath can be unfinished: Kimi's skirt has a faint blurred edge there when her arm is raised.
- Textures take about 59 MB (deepseek), 62 MB (grok) and 77 MB (gemini), computed as RGBA without mipmaps. The canvas cap does not change that.
