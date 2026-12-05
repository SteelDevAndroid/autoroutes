import AxeBuilder from '@axe-core/playwright';
import { expect, test } from './fixtures';

test.describe('trafic routier DIR et événements (mode démonstration)', () => {
  test('active les couches trafic mesuré et événements, met à jour la légende et ouvre Sources', async ({ page }) => {
    const errors: string[] = [];
    page.on('pageerror', (error) => { errors.push(error.message); });

    await page.goto('/');
    const map = page.getByRole('region', { name: 'Carte des gares de péage' });
    await map.waitFor();
    await expect(map).toHaveAttribute('data-measured-traffic', 'off');
    await expect(map).toHaveAttribute('data-traffic-events', 'off');

    await page.getByLabel('Trafic mesuré (DIR)').check();
    await page.getByLabel('Événements routiers (DIR)').check();

    await expect(map).toHaveAttribute('data-measured-traffic', 'on');
    await expect(map).toHaveAttribute('data-traffic-events', 'on');
    await expect(page.getByRole('note')).toContainText('DONNÉES SIMULÉES');

    await page.getByRole('button', { name: 'Légende', exact: true }).click();
    await expect(page.getByText(/Trafic routier mesuré \(DIR\)/)).toBeVisible();
    await expect(page.getByText(/Événements routiers DIR/)).toBeVisible();

    await page.getByRole('button', { name: 'Sources' }).click();
    const sourcesPanel = page.getByRole('region', { name: 'Sources et couverture trafic' });
    await expect(sourcesPanel).toBeVisible();
    await expect(sourcesPanel).toContainText('Réseau non concédé (DIR)');
    await expect(sourcesPanel).toContainText('80 %');
    await expect(sourcesPanel).toContainText('Réseau concédé (SCA)');
    await expect(sourcesPanel).toContainText('0 %');
    await expect(sourcesPanel).toContainText('Non accessible (identifiants absents)');
    await expect(sourcesPanel).toContainText('Licence Ouverte 2.0');

    const axe = await new AxeBuilder({ page }).exclude('.maplibregl-canvas').analyze();
    expect(axe.violations.filter((v) => v.impact === 'critical' || v.impact === 'serious').map((v) => v.id)).toEqual([]);
    expect(errors).toEqual([]);
  });
});
